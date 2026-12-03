package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.domain.KgfSourceDoc;
import org.dromara.kgf.biz.domain.bo.PublishBo;
import org.dromara.kgf.biz.domain.bo.UpdateLessonsBo;
import org.dromara.kgf.biz.domain.vo.CourseDetailVo;
import org.dromara.kgf.biz.domain.vo.CourseInfoVo;
import org.dromara.kgf.biz.domain.vo.CourseListVo;
import org.dromara.kgf.biz.domain.vo.CourseProgressVo;
import org.dromara.kgf.biz.domain.vo.LessonVo;
import org.dromara.kgf.biz.domain.vo.MediaCheckVo;
import org.dromara.kgf.biz.domain.vo.MediaVo;
import org.dromara.kgf.biz.domain.vo.VoicePreviewVo;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.mapper.KgfSourceDocMapper;
import org.dromara.kgf.biz.support.ComplianceKeywords;
import org.dromara.kgf.biz.support.CanonicalJson;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.CourseJsonException;
import org.dromara.kgf.biz.support.CourseStep;
import org.dromara.kgf.biz.support.DocParser;
import org.dromara.kgf.biz.support.TamperDemo;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 课程的创建、查询与审核编辑（后台接口背后的业务）。 */
@Service
@RequiredArgsConstructor
public class KgfCourseService {

    static final List<String> LANGS = List.of("zh", "en", "ja");
    static final int DEFAULT_PRICE_FEN = 9900;

    private final KgfCourseMapper courseMapper;
    private final KgfSourceDocMapper docMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfMediaMapper mediaMapper;
    private final KgfAvatarService avatars;
    private final KgfMediaAssetService mediaAssets;
    private final ComplianceService compliance;
    private final KgfCoursePipeline pipeline;
    private final KgfPublishPipeline publishPipeline;
    private final KgfAudioService audio;
    private final KgfVoiceResolver voiceResolver;
    private final KgfPipelineRunner runner;
    private final TransactionTemplate tx;

    // ---- 创建与生成 ----

    /** 解析资料、建课程，并把生成管线交给线程池；返回课程 ID。 */
    public Long createAndStart(String title, String fileName, String rawText) {
        return createAndStart(title, fileName, rawText, null, null);
    }

    /**
     * 解析资料、建课程，并在后台生成前固定讲师形象与声音档案。
     * 选择为空时沿用平台默认形象及其性别对应的默认声音。
     */
    public Long createAndStart(String title, String fileName, String rawText, Long avatarMediaId, String voiceId) {
        String docTitle = title == null ? "" : title.strip();
        if (docTitle.isEmpty()) {
            throw new ServiceException("请填写资料标题");
        }
        docTitle = Texts.truncate(docTitle, 200);
        DocParser.ParsedDoc parsed;
        try {
            parsed = DocParser.parse(rawText);
        } catch (IllegalArgumentException e) {
            throw new ServiceException(e.getMessage());
        }


        KgfSourceDoc doc = new KgfSourceDoc();
        doc.setTitle(docTitle);
        doc.setFileName(Texts.truncate(fileName, 255));
        doc.setFullText(parsed.fullText());
        doc.setParaCount(parsed.paragraphs().size());
        doc.setSha256(parsed.sha256());

        Long selectedAvatarId = avatarMediaId != null ? avatarMediaId : avatars.defaultAvatarId();
        if (selectedAvatarId != null && !avatars.isPreset(selectedAvatarId)) {
            throw new ServiceException("所选讲师形象不存在");
        }
        String avatarGender = avatars.genderOf(selectedAvatarId);
        String selectedVoiceId;
        try {
            selectedVoiceId = resolveVoiceProfileId(voiceId, avatarGender);
        } catch (IllegalArgumentException e) {
            throw new ServiceException(e.getMessage());
        }

        if (!selectedVoiceId.isEmpty()) voiceResolver.resolve(selectedVoiceId, "zh", KgfVoiceProfileService.tenant(), KgfVoiceProfileService.actor());
        KgfCourse course = new KgfCourse();
        course.setTitle(docTitle);
        course.setSummary("");
        course.setStatus(KgfCourse.GENERATING);
        course.setStep(CourseStep.PARSE);
        course.setPriceFen(DEFAULT_PRICE_FEN);
        course.setFlagged("0");
        course.setVersion(0);
        course.setAvatarMediaId(selectedAvatarId);
        if (!selectedVoiceId.isEmpty()) {
            ObjectNode ext = CourseJson.mapper().createObjectNode();
            ext.put("voiceProfileId", selectedVoiceId);
            if (!avatarGender.isEmpty()) {
                ext.put("avatarGender", avatarGender);
            }
            course.setExtJson(ext.toString());
        }
        tx.executeWithoutResult(status -> {
            docMapper.insert(doc);
            course.setSourceDocId(doc.getId());
            courseMapper.insert(course);
        });

        Long courseId = course.getId();
        String tenantId = TenantHelper.getTenantId();
        try {
            runner.submit(() -> pipeline.run(courseId, tenantId));
        } catch (ServiceException e) {
            pipeline.markFailed(courseId, CourseStep.PARSE, e);
            throw e;
        }
        return courseId;
    }

    /** Resolve and validate a platform voice profile before any generation call is scheduled. */
    static String resolveVoiceProfileId(String requestedVoiceId, String avatarGender) {
        String requested = requestedVoiceId == null ? "" : requestedVoiceId.trim();
        if (!requested.isEmpty() && !isAllowedVoiceId(requested)
            || !requested.isEmpty() && KgfAvatarService.voicePreset(requested) != null
            && !KgfAvatarService.voiceMatchesGender(requested, avatarGender)) {
            throw new IllegalArgumentException("所选声音与讲师形象性别不匹配或不存在");
        }
        if (!requested.isEmpty()) {
            return requested;
        }
        if (avatarGender == null || avatarGender.isBlank()) {
            return "";
        }
        String fallback = KgfAvatarService.defaultVoiceId(avatarGender);
        return fallback == null ? "" : fallback;
    }

    static boolean isAllowedVoiceId(String voiceId) {
        if (voiceId == null || voiceId.isBlank() || voiceId.length() > 160) {
            return false;
        }
        for (int i = 0; i < voiceId.length(); i++) {
            if (Character.isISOControl(voiceId.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** 限制试听文本开销；实际音频由后端裁为最多 8 秒，短文本保持真实时长。 */
    static int previewMaxChars(String lang) {
        return "en".equals(lang) ? 64 : 32;
    }

    /** 旧内置档案按语言映射；其他音色必须经过本人档案或系统目录授权解析。 */
    static String previewProviderVoiceId(String selectedVoice, String lang) {
        String mapped = KgfAvatarService.voiceIdFor(selectedVoice, lang);
        if (mapped == null) throw new IllegalArgumentException("该音色须通过本人或系统目录授权解析");
        return mapped;
    }

    /** 试听短音频：只返回内存中的 data URL，不写正式课程媒体。 */
    public VoicePreviewVo previewVoice(Long id, String lang, String voiceId, String text) {
        KgfCourse course = require(id);
        mediaAssets.requireReadyForCourse(id);
        if (!KgfCourse.REVIEW.equals(course.getStatus())) {
            throw new ServiceException("课程必须处于待审核状态才能试听");
        }
        if (!LANGS.contains(lang)) {
            throw new ServiceException("试听语言只支持中文、英文和日语");
        }
        String selectedVoice = voiceId == null ? "" : voiceId.trim();
        if (!isAllowedVoiceId(selectedVoice)) {
            throw new ServiceException("请选择有效音色");
        }
        String previewText = previewText(id, lang, text);
        var selection = voiceResolver.forCurrentCourse(course, selectedVoice, lang);
        String providerVoiceId = selection.providerVoiceId();
        KgfAudioService.Preview preview = audio.preview(previewText, lang, providerVoiceId);
        String fingerprint = org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(lang + "|" + selectedVoice + "|" + previewText + "|" + selection.evidence());
        tx.executeWithoutResult(status -> {
            KgfCourse latest = requireForUpdate(id, KgfCourse.REVIEW);
            if (!selection.evidence().equals(voiceResolver.forCurrentCourse(latest, selectedVoice, lang).evidence())) {
                throw new ServiceException("试听期间音色授权已变化，请重新审核");
            }
            ObjectNode ext = KgfPublishPipeline.extOf(latest);
            ObjectNode last = ext.putObject("lastVoicePreview");
            last.put("lang", lang);
            last.put("voiceId", selectedVoice);
            last.put("selectionEvidence", selection.evidence());
            last.put("text", previewText);
            last.put("fingerprint", fingerprint);
            last.put("createdAt", new Date().toInstant().toString());
            ext.put("voicePreviewConfirmed", false);
            int updated = courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, id)
                .set(KgfCourse::getExtJson, ext.toString())
                .set(KgfCourse::getUpdateTime, new Date()));
            if (updated != 1) throw new ServiceException("课程状态已变化，请刷新后重试");
        });
        return new VoicePreviewVo(lang, selectedVoice, previewText, "data:audio/" + preview.format() + ";base64,"
            + Base64.getEncoder().encodeToString(preview.audio()), preview.durationMs(), fingerprint, false);
    }

    /** 确认最近一次试听；只有确认过的指纹才能允许发布。 */
    public void confirmVoicePreview(Long id, String lang, String voiceId, String fingerprint) {
        tx.executeWithoutResult(status -> {
            KgfCourse course = requireForUpdate(id, KgfCourse.REVIEW);
            ObjectNode ext = KgfPublishPipeline.extOf(course);
            JsonNode last = ext.path("lastVoicePreview");
            if (lang == null || voiceId == null || fingerprint == null
                || !lang.equals(last.path("lang").asText()) || !voiceId.equals(last.path("voiceId").asText())
                || !fingerprint.equals(last.path("fingerprint").asText())) {
                throw new ServiceException("试听配置已变化，请重新试听后确认");
            }
            var selection = voiceResolver.forCurrentCourse(course, voiceId, lang);
            if (!selection.evidence().equals(last.path("selectionEvidence").asText())
                || !fingerprint.equals(org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(
                    lang + "|" + voiceId + "|" + last.path("text").asText() + "|" + selection.evidence()))) {
                throw new ServiceException("试听的源素材版本或授权已变化，请重新试听");
            }
            JsonNode confirmedPreview = last.deepCopy();
            voiceResolver.bindConfirmed(course, selection);
            ext = KgfPublishPipeline.extOf(requireForUpdate(id, KgfCourse.REVIEW));
            ext.set("lastVoicePreview", confirmedPreview);
            ext.put("voicePreviewConfirmed", true);
            ext.put("voicePreviewConfirmedAt", new Date().toInstant().toString());
            ext.put("voiceProfileId", voiceId);
            int updated = courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, id)
                .set(KgfCourse::getExtJson, ext.toString())
                .set(KgfCourse::getUpdateTime, new Date()));
            if (updated != 1) throw new ServiceException("课程状态已变化，请刷新后重试");
        });
    }

    private String previewText(Long courseId, String lang, String requested) {
        String value = requested == null ? "" : Texts.stripSourceAnchors(requested).trim();
        if (value.isEmpty()) {
            KgfLesson lesson = lessonMapper.selectOne(new LambdaQueryWrapper<KgfLesson>()
                .eq(KgfLesson::getCourseId, courseId).eq(KgfLesson::getLang, lang).orderByAsc(KgfLesson::getSeq).last("limit 1"));
            if (lesson != null) {
                value = Texts.stripSourceAnchors(lesson.getScript());
            }
        }
        if (value.isEmpty()) {
            KgfCourse course = require(courseId);
            KgfSourceDoc doc = course.getSourceDocId() == null ? null : docMapper.selectById(course.getSourceDocId());
            value = doc == null ? "" : Texts.stripSourceAnchors(doc.getFullText());
        }
        value = Texts.truncate(value.replaceAll("\\s+", " ").trim(), previewMaxChars(lang));
        if (value.isEmpty()) {
            throw new ServiceException("没有可试听的文本");
        }
        return value;
    }

    // ---- 查询 ----

    public TableDataInfo<CourseListVo> list(String status, PageQuery pageQuery) {
        Page<KgfCourse> page = courseMapper.selectPage(pageQuery.build(), new LambdaQueryWrapper<KgfCourse>()
            .select(KgfCourse::getId, KgfCourse::getTitle, KgfCourse::getSummary, KgfCourse::getStatus,
                KgfCourse::getStep, KgfCourse::getFlagged, KgfCourse::getVersion, KgfCourse::getPublishedAt,
                KgfCourse::getCreateTime)
            .eq(StringUtils.isNotBlank(status), KgfCourse::getStatus, status)
            .orderByDesc(KgfCourse::getCreateTime)
            .orderByDesc(KgfCourse::getId));
        List<CourseListVo> rows = page.getRecords().stream().map(CourseListVo::from).toList();
        return new TableDataInfo<>(rows, page.getTotal());
    }

    public CourseProgressVo progress(Long id) {
        KgfCourse course = require(id);
        return new CourseProgressVo(course.getStatus(), course.getStep() == null ? "" : course.getStep(),
            course.getErrorMsg() == null ? "" : course.getErrorMsg());
    }

    public CourseDetailVo detail(Long id) {
        KgfCourse course = require(id);

        KgfSourceDoc doc = course.getSourceDocId() == null ? null : docMapper.selectById(course.getSourceDocId());
        List<CourseDetailVo.ParagraphVo> paragraphs = new ArrayList<>();
        if (doc != null) {
            List<String> texts = DocParser.splitFullText(doc.getFullText());
            for (int i = 0; i < texts.size(); i++) {
                paragraphs.add(new CourseDetailVo.ParagraphVo(DocParser.label(i), texts.get(i)));
            }
        }

        Map<String, List<LessonVo>> lessons = new LinkedHashMap<>();
        LANGS.forEach(lang -> lessons.put(lang, new ArrayList<>()));
        for (KgfLesson lesson : lessonMapper.selectList(new LambdaQueryWrapper<KgfLesson>()
            .eq(KgfLesson::getCourseId, id).orderByAsc(KgfLesson::getLang).orderByAsc(KgfLesson::getSeq))) {
            lessons.computeIfAbsent(lesson.getLang(), k -> new ArrayList<>()).add(LessonVo.from(lesson));
        }

        List<MediaVo> media = mediaMapper.selectList(new LambdaQueryWrapper<KgfMedia>()
                .select(KgfMedia::getId, KgfMedia::getLessonId, KgfMedia::getLang, KgfMedia::getKind,
                    KgfMedia::getDurationMs, KgfMedia::getMetaJson)
                .eq(KgfMedia::getCourseId, id)
                .eq(KgfMedia::getKind, KgfMedia.AUDIO)
                .orderByAsc(KgfMedia::getId))
            .stream().map(MediaVo::from).toList();

        JsonNode compliance = complianceView(course.getComplianceJson());
        return new CourseDetailVo(CourseInfoVo.from(course), CourseJson.readArray(course.getCardsJson()),
            evalView(course.getEvalJson()), compliance,
            new CourseDetailVo.SourceVo(doc == null ? "" : doc.getTitle(), paragraphs),
            lessons, media, avatars.presets(), avatars.voices(), isBlocked(course.getComplianceJson()));
    }

    // ---- 审核编辑 ----

    /** 创作者编辑中文课节（及讲师形象）：校验后落库，并复查合规。 */
    public void updateLessons(Long id, UpdateLessonsBo bo) {
        // 合规复查只执行本地规则；所有课程读取与修改共用短事务，保留其它操作已保存的扩展字段。
        tx.executeWithoutResult(status -> updateLessonsLocked(id, bo));
    }

    private void updateLessonsLocked(Long id, UpdateLessonsBo bo) {
        if (bo == null || bo.getLessons() == null) {
            throw new ServiceException("缺少课节内容 lessons");
        }
        KgfCourse course = requireForUpdate(id, KgfCourse.REVIEW, KgfCourse.FAILED);
        KgfSourceDoc doc = docMapper.selectById(course.getSourceDocId());
        if (doc == null) {
            throw new ServiceException("找不到课程的资料原文");
        }
        ArrayNode lessons;
        try {
            lessons = CourseJson.validateLessons(bo.getLessons(), doc.getParaCount());
        } catch (CourseJsonException e) {
            throw new ServiceException("课节内容不符合要求：" + e.getMessage());
        }
        long zhCount = lessonMapper.selectCount(new LambdaQueryWrapper<KgfLesson>()
            .eq(KgfLesson::getCourseId, id).eq(KgfLesson::getLang, "zh"));
        if (zhCount != lessons.size()) {
            throw new ServiceException("课程还没有生成完整的中文课节，不能编辑");
        }
        if (bo.getAvatarMediaId() != null && !avatars.isPreset(bo.getAvatarMediaId())) {
            throw new ServiceException("所选讲师形象不存在");
        }

        // 声音档案与形象性别一起校验并写入 ext_json；旧课程没有 voiceProfileId 时仍可使用默认音色。
        Long selectedAvatarId = bo.getAvatarMediaId() != null ? bo.getAvatarMediaId() : course.getAvatarMediaId();
        String avatarGender = avatars.genderOf(selectedAvatarId);
        if (selectedAvatarId != null && avatarGender.isEmpty()) {
            throw new ServiceException("所选讲师形象不存在");
        }
        String requestedVoiceId = bo.getVoiceId() == null ? "" : bo.getVoiceId().trim();
        JsonNode existingExt = CourseJson.readOrNull(course.getExtJson());
        String existingVoiceId = existingExt == null ? "" : existingExt.path("voiceProfileId").asText("");
        String selectedVoiceId = requestedVoiceId.isEmpty() ? existingVoiceId : requestedVoiceId;
        if (!requestedVoiceId.isEmpty() && !isAllowedVoiceId(requestedVoiceId)) {
            throw new ServiceException("所选声音与讲师形象性别不匹配");
        }
        // 形象切换后旧声音档案性别不一致时，自动切到该性别的第一个默认档案。
        if (!avatarGender.isEmpty() && KgfAvatarService.voicePreset(selectedVoiceId) != null
            && !KgfAvatarService.voiceMatchesGender(selectedVoiceId, avatarGender)) {
            selectedVoiceId = KgfAvatarService.defaultVoiceId(avatarGender);
        }
        voiceResolver.forCurrentCourse(course, selectedVoiceId, "zh");
        if (existingVoiceId.startsWith("personal:") && !existingVoiceId.equals(selectedVoiceId)) {
            mediaAssets.unbindCourseAsset(id, "voice");
            existingExt = CourseJson.readOrNull(requireForUpdate(id, KgfCourse.REVIEW, KgfCourse.FAILED).getExtJson());
        }
        ObjectNode recheck = compliance.recheck(course.getComplianceJson(), course.getTitle(), course.getSummary(),
            lessons, CourseJson.readArray(course.getCardsJson()));
        final String persistedVoiceId = selectedVoiceId;
        final String persistedAvatarGender = avatarGender;
        for (JsonNode lesson : lessons) {
            lessonMapper.update(null, new LambdaUpdateWrapper<KgfLesson>()
                .eq(KgfLesson::getCourseId, id)
                .eq(KgfLesson::getLang, "zh")
                .eq(KgfLesson::getSeq, lesson.path("seq").asInt())
                .set(KgfLesson::getTitle, Texts.truncate(lesson.path("title").asText(), 200))
                .set(KgfLesson::getScript, lesson.path("script").asText())
                .set(KgfLesson::getKeyPointsJson, lesson.get("keyPoints").toString())
                .set(KgfLesson::getQuizJson, lesson.get("quiz").toString())
                .set(KgfLesson::getUpdateTime, new Date()));
        }
        LambdaUpdateWrapper<KgfCourse> update = new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, id)
            .set(KgfCourse::getComplianceJson, recheck.toString())
            .set(KgfCourse::getUpdateTime, new Date());
        if (bo.getAvatarMediaId() != null) {
            update.set(KgfCourse::getAvatarMediaId, bo.getAvatarMediaId());
        }
        // 课节、形象或音色发生编辑后，之前的试听确认不再对应当前内容，必须重新试听。
        ObjectNode resetExt = existingExt != null && existingExt.isObject()
            ? (ObjectNode) existingExt.deepCopy() : CourseJson.mapper().createObjectNode();
        if (!persistedVoiceId.isEmpty()) {
            resetExt.put("voiceProfileId", persistedVoiceId);
            if (!persistedAvatarGender.isEmpty()) {
                resetExt.put("avatarGender", persistedAvatarGender);
            }
        }
        resetExt.remove("lastVoicePreview");
        resetExt.put("voicePreviewConfirmed", false);
        update.set(KgfCourse::getExtJson, resetExt.toString());
        if (courseMapper.update(null, update) != 1) throw new ServiceException("课程状态已变化，请刷新后重试");
    }

    // ---- 语音自检 ----

    /** 对已有语音重新自检（字节核对加识别回测），不重新合成；约需一分钟，同步返回。课程正在生成或发布时不允许。 */
    public List<MediaCheckVo> checkMedia(Long id) {
        KgfCourse course = require(id);
        if (KgfCourse.GENERATING.equals(course.getStatus()) || KgfCourse.PUBLISHING.equals(course.getStatus())) {
            throw new ServiceException("课程正在处理中，请稍后再试");
        }
        return audio.checkAll(id, false).stream().map(MediaCheckVo::from).toList();
    }

    // ---- 发布与篡改演示 ----

    /**
     * 确认发布：校验合规与人工确认后，把课程置为 publishing，记录确认人并异步执行发布管线。
     * 生成阶段完成（review）的课程可以发布；发布阶段失败（failed 且已有中文课节）的课程可以直接重新发布。
     */
    public void publish(Long id, PublishBo bo) {
        String[] tenant = new String[1];
        tx.executeWithoutResult(status -> {
            KgfCourse course = requireForUpdate(id, KgfCourse.REVIEW, KgfCourse.FAILED);
            List<KgfLesson> zhLessons = lessonMapper.selectList(new LambdaQueryWrapper<KgfLesson>()
                .eq(KgfLesson::getCourseId, id).eq(KgfLesson::getLang, "zh").orderByAsc(KgfLesson::getSeq));
            if (zhLessons.isEmpty()) throw new ServiceException("课程还没有完整课节，不能发布");
            if (isBlocked(course.getComplianceJson())) throw new ServiceException("存在阻断级合规问题，不能发布，请先修改相关内容");
            JsonNode ext = CourseJson.readOrNull(course.getExtJson());
            if (ext == null || !ext.path("voicePreviewConfirmed").asBoolean(false)) {
                throw new ServiceException("请先完成声音试听并确认，再开始正式合成");
            }
            String selectedId = KgfAudioService.voiceProfileId(course);
            var selection = voiceResolver.forCurrentCourse(course, selectedId, ext.path("lastVoicePreview").path("lang").asText("zh"));
            if (!selectedId.equals(ext.path("lastVoicePreview").path("voiceId").asText())
                || !selection.evidence().equals(ext.path("lastVoicePreview").path("selectionEvidence").asText())) {
                throw new ServiceException("当前音色未完成有效试听确认，请重新试听");
            }
            voiceResolver.forCourseLocked(course, "zh");
            mediaAssets.requireReadyForCourseLocked(id);
            if ("1".equals(course.getFlagged()) && (bo == null || !bo.isConfirmFlagged())) {
                throw new ServiceException("评测未达标，发布前需要人工确认");
            }
            boolean samePublishAttempt = KgfCourse.FAILED.equals(course.getStatus()) && samePublishFingerprint(course, zhLessons);
            LambdaUpdateWrapper<KgfCourse> update = new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, id).eq(KgfCourse::getTenantId, course.getTenantId())
                .in(KgfCourse::getStatus, KgfCourse.REVIEW, KgfCourse.FAILED)
                .set(KgfCourse::getStatus, KgfCourse.PUBLISHING).set(KgfCourse::getStep, CourseStep.TRANSLATE)
                .setSql("error_msg = NULL").set(KgfCourse::getReviewedBy, Texts.truncate(LoginHelper.getUsername(), 64))
                .set(KgfCourse::getReviewedAt, new Date()).set(KgfCourse::getUpdateTime, new Date());
            if (samePublishAttempt) update.set(KgfCourse::getVersion, course.getVersion());
            else update.setSql("version = version + 1");
            if (courseMapper.update(null, update) != 1) throw new ServiceException("课程状态已变化，请刷新后重试");
            tenant[0] = course.getTenantId();
        });
        try {
            runner.submit(() -> publishPipeline.run(id, tenant[0]));
        } catch (ServiceException e) {
            pipeline.markFailed(id, CourseStep.TRANSLATE, e);
            throw e;
        }
    }

    private boolean samePublishFingerprint(KgfCourse course, List<KgfLesson> zhLessons) {
        JsonNode ext = CourseJson.readOrNull(course.getExtJson());
        JsonNode resume = ext == null ? null : ext.path(KgfPublishPipeline.RESUME);
        if (resume == null || !resume.isObject()) {
            return false;
        }
        String fingerprint = CanonicalJson.contentHash(course, zhLessons);
        String voiceProfileId = ext.path("voiceProfileId").asText("");
        String expected = org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(
            fingerprint + "|voiceProfileId=" + voiceProfileId);
        return resume.path("version").asInt(-1) == (course.getVersion() == null ? 0 : course.getVersion())
            && expected.equals(resume.path(KgfPublishPipeline.FINGERPRINT).asText(""));
    }

    /**
     * 篡改演示：on=true 把第 1 课中文讲稿的第 1 个字替换为「＊」并把原字存进 ext_json.tamper，核验随即失败；
     * on=false 还原。返回操作后是否处于篡改状态；重复操作不会出错。
     */
    public boolean tamper(Long id, boolean on) {
        KgfCourse course = require(id);
        if (!KgfCourse.PUBLISHED.equals(course.getStatus())) {
            throw new ServiceException("只有已发布的课程可以做篡改演示");
        }
        KgfLesson lesson = lessonMapper.selectOne(new LambdaQueryWrapper<KgfLesson>()
            .eq(KgfLesson::getCourseId, id).eq(KgfLesson::getLang, "zh").eq(KgfLesson::getSeq, 1));
        if (lesson == null) {
            throw new ServiceException("找不到第 1 课中文课节");
        }
        ObjectNode ext = KgfPublishPipeline.extOf(course);
        JsonNode tamper = ext.get("tamper");
        boolean tampered = tamper != null && tamper.isObject();
        String script = lesson.getScript() == null ? "" : lesson.getScript();
        if (on) {
            if (tampered) {
                return true;
            }
            TamperDemo.Result result = TamperDemo.tamper(script);
            if (result == null) {
                throw new ServiceException("第 1 课讲稿为空，无法演示篡改");
            }
            ObjectNode saved = ext.putObject("tamper");
            saved.put("lessonSeq", 1);
            saved.put("original", result.original());
            writeTamper(id, lesson.getId(), result.tampered(), ext);
            return true;
        }
        if (!tampered) {
            return false;
        }
        String restored = TamperDemo.restore(script, tamper.path("original").asText(""));
        ext.remove("tamper");
        writeTamper(id, lesson.getId(), restored, ext);
        return false;
    }

    private void writeTamper(Long courseId, Long lessonId, String script, ObjectNode ext) {
        tx.executeWithoutResult(status -> {
            requireForUpdate(courseId, KgfCourse.PUBLISHED);
            lessonMapper.update(null, new LambdaUpdateWrapper<KgfLesson>()
                .eq(KgfLesson::getId, lessonId)
                .set(KgfLesson::getScript, script)
                .set(KgfLesson::getUpdateTime, new Date()));
            LambdaUpdateWrapper<KgfCourse> update = new LambdaUpdateWrapper<KgfCourse>()
                .eq(KgfCourse::getId, courseId)
                .set(KgfCourse::getUpdateTime, new Date());
            if (ext.has("tamper")) {
                update.setSql("ext_json = JSON_SET(COALESCE(ext_json, '{}'), '$.tamper', CAST({0} AS JSON))", ext.get("tamper").toString());
            } else {
                update.setSql("ext_json = JSON_REMOVE(COALESCE(ext_json, '{}'), '$.tamper')");
            }
            if (courseMapper.update(null, update) != 1) throw new ServiceException("课程状态已变化，请刷新后重试");
        });
    }

    // ---- 共用 ----

    private KgfCourse requireForUpdate(Long id, String... allowedStatuses) {
        KgfCourse course = id == null ? null : courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
            .eq(KgfCourse::getId, id).last("FOR UPDATE"));
        if (course == null) throw new ServiceException("课程不存在");
        if (!List.of(allowedStatuses).contains(course.getStatus())) {
            throw new ServiceException("课程状态已变化，请刷新后重试");
        }
        return course;
    }

    KgfCourse require(Long id) {
        KgfCourse course = id == null ? null : courseMapper.selectById(id);
        if (course == null) {
            throw new ServiceException("课程不存在");
        }
        return course;
    }

    /** 存在阻断级合规问题（任一道关）则不允许发布。 */
    static boolean isBlocked(String complianceJson) {
        JsonNode node = CourseJson.readOrNull(complianceJson);
        if (node == null) {
            return false;
        }
        for (JsonNode issue : node.path("issues")) {
            if (ComplianceKeywords.BLOCK.equals(issue.path("level").asText())) {
                return true;
            }
        }
        return false;
    }

    /** 评测结果的前端视图：{coverage, quiz, notes}，百分制；还没有评测时数值为 null。 */
    static JsonNode evalView(String evalJson) {
        ObjectNode view = CourseJson.mapper().createObjectNode();
        JsonNode eval = CourseJson.readOrNull(evalJson);
        if (eval != null && eval.path("coverage").isNumber()) {
            view.set("coverage", eval.get("coverage"));
        } else {
            view.putNull("coverage");
        }
        if (eval != null && eval.path("quiz").isNumber()) {
            view.set("quiz", eval.get("quiz"));
        } else {
            view.putNull("quiz");
        }
        view.set("notes", eval != null && eval.path("notes").isArray()
            ? eval.get("notes") : CourseJson.mapper().createArrayNode());
        return view;
    }

    /** 合规结果的前端视图：{issues, available}；还没有结果时 available=false。 */
    static JsonNode complianceView(String complianceJson) {
        ObjectNode view = CourseJson.mapper().createObjectNode();
        JsonNode node = CourseJson.readOrNull(complianceJson);
        view.set("issues", node != null && node.path("issues").isArray()
            ? node.get("issues") : CourseJson.mapper().createArrayNode());
        view.put("available", node != null && node.path("available").asBoolean(true));
        return view;
    }
}
