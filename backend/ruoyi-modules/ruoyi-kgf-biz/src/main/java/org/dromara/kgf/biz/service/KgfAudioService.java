package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.minimax.AsrClient;
import org.dromara.kgf.ai.minimax.SpeechClient;
import org.dromara.kgf.ai.minimax.asr.AsrRequest;
import org.dromara.kgf.ai.minimax.asr.AsrResult;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.SubtitleSplitter;
import org.dromara.kgf.biz.support.TextSimilarity;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * 课节语音：合成与存储，以及两项自检。
 * <ul>
 *   <li>字节核对：按公开媒体接口相同的读取路径（对象存储）取回字节，与合成时记下的 SHA-256 比对 → bytesOk。
 *       合成时没有记 SHA-256 的旧语音只能比字节数（bytesBasis = size）。</li>
 *   <li>识别回测：asr-1.0 转写，与讲稿比对相似度（1 − 归一化编辑距离，中日按字、英文按词），≥ 0.85 通过。</li>
 * </ul>
 * 结果写入 kgf_media.meta_json.check。发布时未通过的语音自动重新合成一次再检；仍未通过，课程置 flagged='1'。
 * 识别并发不超过 2。识别接口本身出错（不是没识别准）时不重新合成，只记录原因并让课程进入人工确认。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KgfAudioService {

    static final String SPEECH_SCENE = "speech.lesson";
    static final String CHECK_SCENE = "speech.selfcheck";
    static final int ASR_CONCURRENCY = 2;
    static final List<String> LANGS = List.of("zh", "en", "ja");
    /** mp3 128 kbps：每毫秒 16 字节，仅在接口既没给时长也没给字幕时间时用来估算。 */
    private static final int BYTES_PER_MS = 16;

    private final KgfCourseMapper courseMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfMediaMapper mediaMapper;
    private final SpeechClient speechClient;
    private final AsrClient asrClient;
    private final KgfMediaStore mediaStore;
    private final KgfVoiceResolver voiceResolver;
    private final VoicePreviewAudioPreparer previewAudio;

    /** 一段语音的自检结果；error 非空表示检查本身没能完成（读取或识别接口出错）。 */
    public record Check(boolean bytesOk, String bytesBasis, double similarity, boolean passed, String asrText,
                        String error) {

        /** 只有「检查完成但没通过」才值得重新合成；接口出错重合成也没用。 */
        boolean needsResynthesis() {
            return error == null && !passed;
        }
    }

    /** 自检报告的一行。 */
    public record ClipResult(KgfMedia media, KgfLesson lesson, Check check, boolean resynthesized) {
    }

    record BytesCheck(boolean ok, String basis) {
    }

    /** 试听结果不落正式媒体表，只在当前请求内返回。 */
    public record Preview(byte[] audio, String format, long durationMs) {
    }

    public Preview preview(String text, String lang, String voiceId) {
        String script = Texts.stripSourceAnchors(text);
        SpeechResult result = speechClient.synthesize(AiCallMeta.scene("speech.preview"),
            new SpeechRequest(script, lang, voiceId, null));
        var clip = previewAudio.prepare(result.audio(), result.format());
        return new Preview(clip.bytes(), clip.format(), clip.durationMs());
    }

    // ---- 合成 ----

    /** 合成一个课节的语音，存对象存储，字幕与时长写 kgf_media（meta_json 记下字节数与 SHA-256）；返回已入库的记录。 */
    public KgfMedia synthesize(KgfCourse course, KgfLesson lesson) {
        String lang = lesson.getLang();
        String script = Texts.stripSourceAnchors(lesson.getScript());
        String profileId = voiceProfileId(course);
        var selection = voiceResolver.forCourse(course, lang);
        String voiceId = selection.providerVoiceId();
        SpeechRequest request = new SpeechRequest(script, lang, voiceId, null);
        SpeechResult speech = speechClient.synthesize(AiCallMeta.scene(SPEECH_SCENE), request);
        if (!selection.evidence().equals(voiceResolver.forCourse(course, lang).evidence())) {
            throw new org.dromara.common.core.exception.ServiceException("语音生成期间授权或音色已变化，结果未写入课程");
        }
        long durationMs = durationOf(speech);
        List<SubtitleSplitter.Line> lines = SubtitleSplitter.build(script, speech.subtitles(), durationMs);
        int version = course.getVersion() == null ? 0 : course.getVersion();

        String key = "kgf/audio/" + course.getTenantId() + "/" + course.getId() + "/v" + version + "/" + lang + "-"
            + lesson.getSeq() + "-" + UUID.randomUUID().toString().replace("-", "") + ".mp3";
        mediaStore.put(key, speech.audio(), "audio/mpeg");

        ObjectNode meta = CourseJson.mapper().createObjectNode();
        meta.put("format", "mp3");
        meta.put("bytes", speech.audio().length);
        meta.put("sha256", LedgerCrypto.sha256Hex(speech.audio()));
        meta.put("billedChars", speech.billedChars());
        meta.put("version", version);
        if (voiceId != null) {
            meta.put("voiceId", voiceId);
            meta.put("voiceProfileId", profileId);
        }

        KgfMedia media = new KgfMedia();
        media.setCourseId(course.getId());
        media.setLessonId(lesson.getId());
        media.setLang(lang);
        media.setKind(KgfMedia.AUDIO);
        media.setObjectKey(key);
        media.setContentType("audio/mpeg");
        media.setDurationMs((int) Math.min(durationMs, Integer.MAX_VALUE));
        media.setSubtitleJson(toJson(lines));
        media.setMetaJson(meta.toString());
        media.setCreateBy(course.getCreateBy());
        media.setCreateDept(course.getCreateDept());
        mediaMapper.insert(media);
        return media;
    }

    /** 读取课程声音档案；旧课程没有档案时返回空，由统一解析器选择内置默认音色。 */
    static String voiceProfileId(KgfCourse course) {
        JsonNode ext = CourseJson.readOrNull(course.getExtJson());
        return ext == null ? "" : ext.path("voiceProfileId").asText("");
    }

    /** 音频时长：优先接口给的 audio_length，其次字幕末尾时间，最后按码率估算。 */
    static long durationOf(SpeechResult speech) {
        if (speech.durationMs() > 0) {
            return speech.durationMs();
        }
        if (speech.subtitles() != null && !speech.subtitles().isEmpty()) {
            long end = speech.subtitles().get(speech.subtitles().size() - 1).endMs();
            if (end > 0) {
                return end;
            }
        }
        return Math.max(1, speech.audio().length / BYTES_PER_MS);
    }

    // ---- 自检 ----

    /**
     * 对课程已有的全部语音自检并把结果写回 meta_json.check，再更新课程的 flagged。
     * resynthesize=true（发布时）：没通过的语音重新合成一次再检；false（手动重新自检）：不重新合成。
     */
    public List<ClipResult> checkAll(Long courseId, boolean resynthesize) {
        KgfCourse course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new ServiceException("课程不存在");
        }
        Map<Long, KgfLesson> lessons = new HashMap<>();
        lessonMapper.selectList(new LambdaQueryWrapper<KgfLesson>().eq(KgfLesson::getCourseId, courseId))
            .forEach(lesson -> lessons.put(lesson.getId(), lesson));
        List<KgfMedia> clips = new ArrayList<>(mediaMapper.selectList(new LambdaQueryWrapper<KgfMedia>()
            .eq(KgfMedia::getCourseId, courseId)
            .eq(KgfMedia::getKind, KgfMedia.AUDIO)));
        clips.sort((a, b) -> {
            int byLang = Integer.compare(LANGS.indexOf(a.getLang()), LANGS.indexOf(b.getLang()));
            if (byLang != 0) {
                return byLang;
            }
            KgfLesson la = lessons.get(a.getLessonId());
            KgfLesson lb = lessons.get(b.getLessonId());
            return Integer.compare(la == null ? 0 : la.getSeq(), lb == null ? 0 : lb.getSeq());
        });
        if (clips.isEmpty()) {
            throw new ServiceException("课程还没有语音，不能自检");
        }

        String tenantId = currentTenantId();
        List<Check> checks = runChecks(clips, lessons, tenantId);
        List<ClipResult> results = new ArrayList<>();
        for (int i = 0; i < clips.size(); i++) {
            KgfMedia media = clips.get(i);
            KgfLesson lesson = lessons.get(media.getLessonId());
            Check check = checks.get(i);
            boolean resynthesized = false;
            if (resynthesize && lesson != null && check.needsResynthesis()) {
                log.warn("课程 {} 的 {} 第 {} 课语音自检未通过（字节 {}，相似度 {}），重新合成一次", courseId, media.getLang(),
                    lesson.getSeq(), check.bytesOk(), check.similarity());
                KgfMedia fresh = synthesize(course, lesson);
                mediaMapper.deleteById(media.getId());
                mediaStore.deleteQuietly(media.getObjectKey());
                media = fresh;
                check = runChecks(List.of(fresh), lessons, tenantId).get(0);
                resynthesized = true;
            }
            saveCheck(media, check, resynthesized);
            results.add(new ClipResult(media, lesson, check, resynthesized));
        }
        applyFlag(courseId, results);
        return results;
    }

    /** 并发不超过 2 地逐段检查；返回顺序与 clips 一致。 */
    private List<Check> runChecks(List<KgfMedia> clips, Map<Long, KgfLesson> lessons, String tenantId) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(ASR_CONCURRENCY, clips.size()));
        try {
            List<Future<Check>> futures = new ArrayList<>();
            for (KgfMedia media : clips) {
                futures.add(pool.submit(() -> inTenant(tenantId, () -> check(media, lessons.get(media.getLessonId())))));
            }
            List<Check> checks = new ArrayList<>();
            for (Future<Check> future : futures) {
                try {
                    checks.add(future.get());
                } catch (Exception e) {
                    checks.add(new Check(false, "none", 0, false, "", "自检异常：" + message(e)));
                }
            }
            return checks;
        } finally {
            pool.shutdown();
        }
    }

    /** 当前租户；识别线程里没有登录态，要把它带过去（单测里可覆盖）。 */
    String currentTenantId() {
        return TenantHelper.getTenantId();
    }

    <T> T inTenant(String tenantId, Supplier<T> task) {
        return TenantHelper.dynamic(tenantId, task);
    }

    /** 检查一段语音：读回字节核对，再识别回测。 */
    Check check(KgfMedia media, KgfLesson lesson) {
        if (lesson == null) {
            return new Check(false, "none", 0, false, "", "找不到这段语音对应的课节");
        }
        byte[] bytes;
        try {
            bytes = mediaStore.get(media.getObjectKey());
        } catch (RuntimeException e) {
            return new Check(false, "read", 0, false, "", "读取对象存储失败：" + message(e));
        }
        BytesCheck bytesCheck = compareBytes(bytes, CourseJson.readOrNull(media.getMetaJson()));
        String lang = media.getLang();
        try {
            AsrResult asr = asrClient.transcribe(AiCallMeta.scene(CHECK_SCENE),
                new AsrRequest(bytes, "lesson-" + lesson.getSeq() + "-" + lang + ".mp3", "audio/mpeg", lang));
            double similarity = TextSimilarity.similarity(Texts.stripSourceAnchors(lesson.getScript()), asr.text(), lang);
            return new Check(bytesCheck.ok(), bytesCheck.basis(), Math.round(similarity * 10_000.0) / 10_000.0,
                bytesCheck.ok() && similarity >= TextSimilarity.PASS_THRESHOLD, asr.text(), null);
        } catch (RuntimeException e) {
            return new Check(bytesCheck.ok(), bytesCheck.basis(), 0, false, "", "语音识别失败：" + message(e));
        }
    }

    /** 优先比 SHA-256；合成时没记 SHA-256 的旧语音只比字节数。 */
    static BytesCheck compareBytes(byte[] bytes, JsonNode meta) {
        String sha = meta == null ? "" : meta.path("sha256").asText("");
        if (!sha.isEmpty()) {
            return new BytesCheck(LedgerCrypto.sha256Hex(bytes).equals(sha), "sha256");
        }
        long size = meta == null ? -1 : meta.path("bytes").asLong(-1);
        return new BytesCheck(size >= 0 && size == bytes.length, "size");
    }

    private void saveCheck(KgfMedia media, Check check, boolean resynthesized) {
        JsonNode existing = CourseJson.readOrNull(media.getMetaJson());
        ObjectNode meta = existing != null && existing.isObject() ? (ObjectNode) existing : CourseJson.mapper().createObjectNode();
        meta.set("check", checkNode(check, resynthesized));
        media.setMetaJson(meta.toString());
        mediaMapper.update(null, new LambdaUpdateWrapper<KgfMedia>()
            .eq(KgfMedia::getId, media.getId())
            .set(KgfMedia::getMetaJson, media.getMetaJson())
            .set(KgfMedia::getUpdateTime, new Date()));
    }

    static ObjectNode checkNode(Check check, boolean resynthesized) {
        ObjectNode node = CourseJson.mapper().createObjectNode();
        node.put("bytesOk", check.bytesOk());
        node.put("bytesBasis", check.bytesBasis());
        node.put("similarity", check.similarity());
        node.put("passed", check.passed());
        node.put("asrText", check.asrText());
        node.put("resynthesized", resynthesized);
        if (check.error() != null) {
            node.put("error", check.error());
        }
        node.put("checkedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return node;
    }

    /**
     * 有语音没通过 → 课程 flagged='1'，并在 ext_json.audioCheck 记录数量；全部通过 → 去掉该记录，
     * flagged 回到评测与合规本身决定的值。
     */
    private void applyFlag(Long courseId, List<ClipResult> results) {
        KgfCourse course = courseMapper.selectById(courseId);
        if (course == null) throw new ServiceException("课程不存在");
        long failed = results.stream().filter(r -> !r.check().passed()).count();
        LambdaUpdateWrapper<KgfCourse> update = new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, courseId)
            .set(KgfCourse::getFlagged, failed > 0 || baseFlagged(course) ? "1" : "0")
            .set(KgfCourse::getUpdateTime, new Date());
        if (failed > 0) {
            ObjectNode audio = CourseJson.mapper().createObjectNode();
            audio.put("failed", failed);
            audio.put("total", results.size());
            audio.put("checkedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            update.setSql("ext_json = JSON_SET(COALESCE(ext_json, '{}'), '$.audioCheck', CAST({0} AS JSON))", audio.toString());
        } else {
            update.setSql("ext_json = JSON_REMOVE(COALESCE(ext_json, '{}'), '$.audioCheck')");
        }
        // 单条原子更新只修改自检键；不把识别调用之前或并行配乐操作的旧 ext_json 写回。
        courseMapper.update(null, update);
    }

    /** 评测未达标或合规第二道关没能完成，本身就需要人工确认。 */
    static boolean baseFlagged(KgfCourse course) {
        JsonNode eval = CourseJson.readOrNull(course.getEvalJson());
        JsonNode compliance = CourseJson.readOrNull(course.getComplianceJson());
        return (eval != null && eval.path("flagged").asBoolean(false))
            || (compliance != null && compliance.hasNonNull("judgeError"));
    }

    private static String message(Throwable e) {
        return Texts.truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 300);
    }

    private static String toJson(Object value) {
        try {
            return CourseJson.mapper().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("字幕无法序列化", e);
        }
    }
}
