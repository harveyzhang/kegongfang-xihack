package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLedgerEntry;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.support.CanonicalJson;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.CourseJsonException;
import org.dromara.kgf.biz.support.CourseStep;
import org.dromara.kgf.biz.support.CourseTranslation;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 发布管线（在 kgfPipelineExecutor 线程里运行）：翻译英日 → 每课节 × 中英日语音与字幕 → 写存证 → 已发布。
 * 进入时课程已是 publishing 且 version 已加 1（见 KgfCourseService.publish）。AI 调用都在事务之外。
 * 任何一步失败写 error_msg 并置 failed。每个外部调用成功后都会把检查点写入课程 ext_json，
 * 同一发布版本重试时只补失败的语言、课节语音或后续阶段；发布版本变化时检查点自动失效。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KgfPublishPipeline {

    static final String TRANSLATE = "translate.course";
    static final String OBJECT_TYPE = "course";
    static final String RESUME = "publishResume";
    static final String FINGERPRINT = "fingerprint";
    static final List<String> TRANSLATED_LANGS = List.of("en", "ja");
    static final List<String> ALL_LANGS = List.of("zh", "en", "ja");
    private static final int TRANSLATE_ATTEMPTS = 2;
    private static final double TRANSLATE_TEMPERATURE = 0.3;

    private final KgfCourseMapper courseMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfMediaMapper mediaMapper;
    private final ChatClient chatClient;
    private final PromptTemplateService prompts;
    private final KgfMediaStore mediaStore;
    private final KgfAudioService audio;
    private final KgfLedgerService ledger;
    private final KgfAvatarService avatars;
    private final KgfCoursePipeline coursePipeline;
    private final TransactionTemplate tx;
    private final KgfMediaAssetService mediaAssets;
    private final KgfVoiceResolver voiceResolver;

    /** 带租户上下文执行（管线线程里没有登录态）。 */
    public void run(Long courseId, String tenantId) {
        TenantHelper.dynamic(tenantId, () -> execute(courseId));
    }

    void execute(Long courseId) {
        String step = CourseStep.TRANSLATE;
        KgfCourse course = null;
        try {
            course = courseMapper.selectById(courseId);
            if (course == null) {
                log.warn("课程 {} 不存在，发布管线退出", courseId);
                return;
            }
            mediaAssets.requireReadyForStoredCourse(course);
            List<KgfLesson> zhLessons = lessonsOf(courseId, "zh");
            if (zhLessons.isEmpty()) {
                throw new IllegalStateException("课程还没有中文课节，不能发布");
            }

            ObjectNode zhJson = zhCourseJson(course, zhLessons);
            String fingerprint = resumeFingerprint(course, zhLessons);
            prepareResume(course, fingerprint);
            setStep(courseId, step);
            for (String lang : TRANSLATED_LANGS) {
                if (translationDone(course, lang, zhLessons.size())) {
                    continue;
                }
                ObjectNode translated = translate(zhJson, lang);
                saveTranslation(course, lang, translated);
                markResumeUnit(course, TRANSLATE, lang);
                saveResume(course);
            }

            step = CourseStep.SPEECH;
            setStep(courseId, step);
            synthesizeAll(course);

            step = CourseStep.SELFCHECK;
            setStep(courseId, step);
            if (!resumeUnitDone(course, CourseStep.SELFCHECK, "complete")) {
                audio.checkAll(courseId, true);
                markResumeUnit(course, CourseStep.SELFCHECK, "complete");
                saveResume(course);
            }

            step = CourseStep.LEDGER;
            setStep(courseId, step);
            mediaAssets.requireReadyForStoredCourse(course);
            // 内容哈希用库里读出来的中文课节计算，与公开核验是同一条读取路径
            String contentHash = CanonicalJson.contentHash(course, lessonsOf(courseId, "zh"));
            KgfLedgerEntry entry = ledger.findByObject(OBJECT_TYPE, courseId, contentHash);
            if (entry == null) {
                entry = ledger.append(OBJECT_TYPE, courseId, contentHash);
            }
            markResumeUnit(course, CourseStep.LEDGER, "complete");
            saveResume(course);

            Long avatarId = course.getAvatarMediaId() != null ? course.getAvatarMediaId() : avatars.defaultAvatarId();
            Long entryId = entry.getId();
            Integer version = course.getVersion();
            tx.executeWithoutResult(status -> {
                KgfCourse current = courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
                    .eq(KgfCourse::getId, courseId).last("FOR UPDATE"));
                if (current == null) throw new IllegalStateException("课程不存在");
                voiceResolver.forCourseLocked(current, "zh");
                mediaAssets.requireReadyForCourseLocked(courseId);
                int updated = courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                    .eq(KgfCourse::getId, courseId)
                    .eq(KgfCourse::getStatus, KgfCourse.PUBLISHING)
                    .eq(KgfCourse::getVersion, version)
                    .set(KgfCourse::getStatus, KgfCourse.PUBLISHED)
                    .set(KgfCourse::getStep, CourseStep.DONE)
                    .set(KgfCourse::getPublishedAt, new Date())
                    .set(KgfCourse::getLedgerEntryId, entryId)
                    .set(avatarId != null, KgfCourse::getAvatarMediaId, avatarId)
                    .setSql("error_msg = NULL")
                    .set(KgfCourse::getUpdateTime, new Date()));
                if (updated != 1) throw new IllegalStateException("课程状态已变化，停止发布");
            });
        } catch (Throwable e) {
            log.error("课程 {} 发布管线失败（步骤 {}）", courseId, step, e);
            coursePipeline.markFailed(courseId, step, e);
        }
    }

    // ---- 翻译 ----

    /** 翻译用的中文课程对象：{title, summary, lessons[{seq,title,script,keyPoints,quiz}]}（不含知识卡片）。 */
    static ObjectNode zhCourseJson(KgfCourse course, List<KgfLesson> zhLessons) {
        ObjectNode root = CourseJson.mapper().createObjectNode();
        root.put("title", course.getTitle());
        root.put("summary", course.getSummary() == null ? "" : course.getSummary());
        ArrayNode lessons = root.putArray("lessons");
        for (KgfLesson lesson : zhLessons) {
            ObjectNode item = lessons.addObject();
            item.put("seq", lesson.getSeq());
            item.put("title", lesson.getTitle());
            item.put("script", lesson.getScript() == null ? "" : lesson.getScript());
            item.set("keyPoints", CourseJson.readArray(lesson.getKeyPointsJson()));
            item.set("quiz", CourseJson.readArray(lesson.getQuizJson()));
        }
        return root;
    }

    /** 调 translate.course；结构与原文不一致时重试 1 次，仍不一致则失败。 */
    private ObjectNode translate(ObjectNode zhJson, String lang) {
        String language = CourseTranslation.languageName(lang);
        CourseJsonException last = null;
        for (int attempt = 1; attempt <= TRANSLATE_ATTEMPTS; attempt++) {
            RenderedPrompt prompt = prompts.render(TRANSLATE, Map.of("language", language, "json", zhJson.toString()));
            String promptText = prompt.text();
            if (last != null) {
                promptText += "\n上一轮返回没有通过 JSON 解析，请修正后只输出完整、合法的 JSON 对象。解析错误："
                    + last.getMessage();
            }
            ChatResult result = chatClient.chat(AiCallMeta.prompt(TRANSLATE, prompt),
                new ChatRequest(List.of(ChatMessage.user(promptText)), TRANSLATE_TEMPERATURE, null, false));
            try {
                if (result.truncated()) {
                    throw new CourseJsonException("模型输出被截断（finish_reason=length）");
                }
                return CourseTranslation.merge(zhJson, CourseJson.parse(result.content()), lang);
            } catch (CourseJsonException e) {
                last = e;
            }
        }
        throw new IllegalStateException(language + "译文不合格（已重试 " + (TRANSLATE_ATTEMPTS - 1) + " 次）："
            + (last == null ? "" : last.getMessage()));
    }

    /** 一个短事务：只重建本次成功的语言，避免另一语言失败时抹掉已经完成的译文。 */
    private void saveTranslation(KgfCourse course, String lang, ObjectNode translated) {
        tx.executeWithoutResult(status -> {
            lessonMapper.delete(new LambdaQueryWrapper<KgfLesson>()
                .eq(KgfLesson::getCourseId, course.getId())
                .eq(KgfLesson::getLang, lang));
            for (JsonNode lesson : translated.get("lessons")) {
                KgfLesson row = new KgfLesson();
                row.setCourseId(course.getId());
                row.setLang(lang);
                row.setSeq(lesson.path("seq").asInt());
                row.setTitle(Texts.truncate(lesson.path("title").asText(), 200));
                row.setScript(lesson.path("script").asText());
                row.setKeyPointsJson(lesson.get("keyPoints").toString());
                row.setQuizJson(lesson.get("quiz").toString());
                row.setCreateBy(course.getCreateBy());
                row.setCreateDept(course.getCreateDept());
                lessonMapper.insert(row);
            }
            ObjectNode ext = extOf(course);
            ObjectNode i18n = ext.with("i18n");
            ObjectNode names = i18n.putObject(lang);
            names.put("title", Texts.truncate(translated.path("title").asText(), 200));
            names.put("summary", Texts.truncate(translated.path("summary").asText(), 500));
            course.setExtJson(ext.toString());
            ObjectNode patch = CourseJson.mapper().createObjectNode();
            patch.putObject("i18n").set(lang, names);
            courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, course.getId())
                .eq(KgfCourse::getTenantId, course.getTenantId())
                .setSql("ext_json = JSON_MERGE_PATCH(COALESCE(ext_json, '{}'), CAST({0} AS JSON))", patch.toString())
                .set(KgfCourse::getUpdateTime, new Date()));
        });
    }

    // ---- 语音与字幕 ----

    /** 每课节 × 中英日各合成一段语音；已有同一发布版本的记录直接复用。 */
    private void synthesizeAll(KgfCourse course) {
        removeStaleAudio(course);
        for (String lang : ALL_LANGS) {
            for (KgfLesson lesson : lessonsOf(course.getId(), lang)) {
                mediaAssets.requireReadyForStoredCourse(course);
                KgfMedia existing = currentAudio(course, lesson);
                String unit = audioUnit(lang, lesson.getSeq());
                if (existing != null) {
                    continue;
                }
                audio.synthesize(course, lesson);
                markResumeUnit(course, CourseStep.SPEECH, unit);
                saveResume(course);
            }
        }
    }

    private void removeStaleAudio(KgfCourse course) {
        String version = String.valueOf(course.getVersion() == null ? 0 : course.getVersion());
        String profileId = KgfAudioService.voiceProfileId(course);
        List<KgfMedia> stale = mediaMapper.selectList(new LambdaQueryWrapper<KgfMedia>()
            .eq(KgfMedia::getCourseId, course.getId())
            .eq(KgfMedia::getKind, KgfMedia.AUDIO));
        for (KgfMedia media : stale) {
            JsonNode meta = CourseJson.readOrNull(media.getMetaJson());
            if (meta == null || !version.equals(meta.path("version").asText())
                || !profileId.equals(meta.path("voiceProfileId").asText(""))) {
                mediaMapper.deleteById(media.getId());
                mediaStore.deleteQuietly(media.getObjectKey());
            }
        }
    }

    private KgfMedia currentAudio(KgfCourse course, KgfLesson lesson) {
        String version = String.valueOf(course.getVersion() == null ? 0 : course.getVersion());
        String profileId = KgfAudioService.voiceProfileId(course);
        KgfMedia media = mediaMapper.selectOne(new LambdaQueryWrapper<KgfMedia>()
            .eq(KgfMedia::getCourseId, course.getId())
            .eq(KgfMedia::getLessonId, lesson.getId())
            .eq(KgfMedia::getLang, lesson.getLang())
            .eq(KgfMedia::getKind, KgfMedia.AUDIO)
            .orderByDesc(KgfMedia::getId)
            .last("limit 1"));
        JsonNode meta = media == null ? null : CourseJson.readOrNull(media.getMetaJson());
        return media != null && meta != null && version.equals(meta.path("version").asText())
            && profileId.equals(meta.path("voiceProfileId").asText("")) ? media : null;
    }

    // ---- 共用 ----

    private List<KgfLesson> lessonsOf(Long courseId, String lang) {
        return lessonMapper.selectList(new LambdaQueryWrapper<KgfLesson>()
            .eq(KgfLesson::getCourseId, courseId)
            .eq(KgfLesson::getLang, lang)
            .orderByAsc(KgfLesson::getSeq));
    }

    /** 当前发布版本的持久化检查点；ext_json 中的其它业务字段始终保留。 */
    static ObjectNode resumeState(KgfCourse course) {
        ObjectNode ext = extOf(course);
        ObjectNode state = resumeState(ext, course);
        course.setExtJson(ext.toString());
        return state;
    }

    private static ObjectNode resumeState(ObjectNode ext, KgfCourse course) {
        JsonNode existing = ext.get(RESUME);
        int version = course.getVersion() == null ? 0 : course.getVersion();
        if (existing == null || !existing.isObject() || existing.path("version").asInt(-1) != version) {
            ObjectNode fresh = CourseJson.mapper().createObjectNode();
            fresh.put("version", version);
            ext.set(RESUME, fresh);
            return fresh;
        }
        return (ObjectNode) existing;
    }

    /** 把某个成功单元写入内存对象；调用方随后由 saveResume 落库。 */
    static void markResumeUnit(KgfCourse course, String step, String unit) {
        ObjectNode ext = extOf(course);
        ObjectNode state = resumeState(ext, course);
        state.with(step).put(unit, true);
        ext.set(RESUME, state);
        course.setExtJson(ext.toString());
    }

    static boolean resumeUnitDone(KgfCourse course, String step, String unit) {
        JsonNode state = resumeState(course);
        return state.path(step).path(unit).asBoolean(false);
    }

    private void prepareResume(KgfCourse course, String fingerprint) {
        ObjectNode ext = extOf(course);
        ObjectNode state = resumeState(ext, course);
        if (!fingerprint.equals(state.path(FINGERPRINT).asText(""))) {
            state.removeAll();
            state.put("version", course.getVersion() == null ? 0 : course.getVersion());
            state.put(FINGERPRINT, fingerprint);
            ext.set(RESUME, state);
            course.setExtJson(ext.toString());
            saveResume(course);
        }
    }

    private void saveResume(KgfCourse course) {
        courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, course.getId())
            .eq(KgfCourse::getTenantId, course.getTenantId())
            .setSql("ext_json = JSON_SET(COALESCE(ext_json, '{}'), '$.publishResume', CAST({0} AS JSON))", resumeState(course).toString())
            .set(KgfCourse::getUpdateTime, new Date()));
    }

    private boolean translationDone(KgfCourse course, String lang, int expectedLessons) {
        if (!resumeUnitDone(course, TRANSLATE, lang)) {
            return false;
        }
        return lessonsOf(course.getId(), lang).size() == expectedLessons;
    }

    private String audioUnit(String lang, int seq) {
        return lang + ":" + seq;
    }

    private String resumeFingerprint(KgfCourse course, List<KgfLesson> zhLessons) {
        String content = CanonicalJson.contentHash(course, zhLessons);
        return LedgerCrypto.sha256Hex(content + "|voiceProfileId=" + KgfAudioService.voiceProfileId(course));
    }

    private void setStep(Long courseId, String step) {
        courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, courseId)
            .set(KgfCourse::getStep, step)
            .set(KgfCourse::getUpdateTime, new Date()));
    }

    static ObjectNode extOf(KgfCourse course) {
        JsonNode ext = CourseJson.readOrNull(course.getExtJson());
        return ext != null && ext.isObject() ? (ObjectNode) ext : CourseJson.mapper().createObjectNode();
    }
}
