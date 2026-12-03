package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLedgerEntry;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.vo.FeaturedVo;
import org.dromara.kgf.biz.domain.vo.PublicCourseVo;
import org.dromara.kgf.biz.domain.vo.PublicLessonVo;
import org.dromara.kgf.biz.domain.vo.VerifyVo;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.support.CanonicalJson;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.LedgerChain;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.LicenseContent;
import org.dromara.kgf.biz.support.SubtitleSplitter;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 免登录的只读数据：数字人课程页、首页入口、媒体字节、存证核验。
 * 公开请求没有租户上下文，所以显式用 TenantHelper.ignore；每个查询都限定 status='published'（或预设形象），
 * 绝不返回未发布的课程。
 */
@Service
@RequiredArgsConstructor
public class KgfPublicService {

    static final String MEDIA_PATH = "/kgf/public/media/";

    private final KgfCourseMapper courseMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfMediaMapper mediaMapper;
    private final KgfLedgerService ledger;
    private final KgfMediaStore mediaStore;
    private final KgfOrderMapper orderMapper;
    private final KgfMediaAssetService mediaAssets;
    private final KgfVoiceResolver voiceResolver;

    /** 媒体字节与类型。 */
    public record MediaPayload(byte[] bytes, String contentType) {
    }

    /** 最近发布的课程；没有则 null。 */
    public FeaturedVo featured() {
        KgfCourse course = TenantHelper.ignore(() -> courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
            .eq(KgfCourse::getStatus, KgfCourse.PUBLISHED)
            .orderByDesc(KgfCourse::getPublishedAt)
            .orderByDesc(KgfCourse::getId)
            .last("limit 1")));
        if (course == null) return null;
        try {
            TenantHelper.ignore(() -> requirePublicVoice(course));
            return new FeaturedVo(course.getId(), course.getTitle());
        } catch (ServiceException e) {
            return null;
        }
    }

    public PublicCourseVo course(Long id, String lang) {
        KgfCourse course = publishedCourse(id);
        if (course == null) {
            if (isOffline(id)) {
                throw new ServiceException(VerifyVo.NOTE_OFFLINE);
            }
            throw new ServiceException("课程不存在或尚未发布");
        }
        String language = lang != null && KgfCourseService.LANGS.contains(lang) ? lang : "zh";

        List<KgfLesson> allLessons = TenantHelper.ignore(() -> lessonMapper.selectList(new LambdaQueryWrapper<KgfLesson>()
            .eq(KgfLesson::getCourseId, course.getId())
            .orderByAsc(KgfLesson::getSeq)));
        List<KgfMedia> audio = TenantHelper.ignore(() -> mediaMapper.selectList(new LambdaQueryWrapper<KgfMedia>()
            .eq(KgfMedia::getCourseId, course.getId())
            .eq(KgfMedia::getKind, KgfMedia.AUDIO)));
        Map<Long, KgfMedia> audioByLesson = new HashMap<>();
        audio.forEach(media -> audioByLesson.put(media.getLessonId(), media));

        List<String> langs = KgfCourseService.LANGS.stream()
            .filter(l -> allLessons.stream().anyMatch(lesson -> l.equals(lesson.getLang())))
            .toList();
        List<PublicLessonVo> lessons = new ArrayList<>();
        for (KgfLesson lesson : allLessons) {
            if (!language.equals(lesson.getLang())) {
                continue;
            }
            KgfMedia media = audioByLesson.get(lesson.getId());
            lessons.add(new PublicLessonVo(lesson.getSeq(), lesson.getTitle(),
                Texts.stripSourceAnchors(lesson.getScript()),
                media == null ? null : MEDIA_PATH + media.getId(),
                media == null ? null : media.getDurationMs(),
                media == null ? List.of() : subtitlesOf(media.getSubtitleJson())));
        }

        String title = course.getTitle();
        String summary = course.getSummary() == null ? "" : course.getSummary();
        JsonNode ext = CourseJson.readOrNull(course.getExtJson());
        if (!"zh".equals(language) && ext != null) {
            JsonNode names = ext.path("i18n").path(language);
            title = names.path("title").asText(title);
            summary = names.path("summary").asText(summary);
        }
        JsonNode music = KgfBackgroundMusicService.snapshot(course);
        KgfMedia background = music == null ? null : TenantHelper.ignore(() -> mediaMapper.selectById(music.path("mediaId").asLong()));
        boolean hasMusic = KgfBackgroundMusicService.isCurrentMusic(course, background);
        return new PublicCourseVo(course.getId(), title, summary, course.getPriceFen(),
            course.getAvatarMediaId() == null ? null : MEDIA_PATH + course.getAvatarMediaId(),
            langs, lessons, course.getLedgerEntryId(), PublicCourseVo.AI_LABEL,
            hasMusic ? MEDIA_PATH + background.getId() : null, hasMusic ? music.path("volume").asDouble(0.2) : 0.2);
    }

    /**
     * 媒体字节：只给「已发布课程的语音」与「预设形象」；其余（含未发布课程的语音）一律当作不存在返回 null。
     */
    public MediaPayload media(Long mediaId) {
        KgfMedia media = mediaId == null ? null : TenantHelper.ignore(() -> mediaMapper.selectById(mediaId));
        if (media == null) {
            return null;
        }
        boolean visible;
        if (KgfMedia.AVATAR.equals(media.getKind())) {
            visible = media.getCourseId() != null && media.getCourseId() == 0L;
        } else if ((KgfMedia.AUDIO.equals(media.getKind()) || KgfMedia.BGM.equals(media.getKind()))
            && media.getCourseId() != null && media.getCourseId() > 0) {
            KgfCourse course = publishedCourse(media.getCourseId());
            visible = course != null && (!KgfMedia.BGM.equals(media.getKind()) || KgfBackgroundMusicService.isCurrentMusic(course, media));
        } else {
            visible = false;
        }
        if (!visible) {
            return null;
        }
        return new MediaPayload(mediaStore.get(media.getObjectKey()),
            media.getContentType() == null ? "application/octet-stream" : media.getContentType());
    }

    /** 核验：重算内容哈希、从首条重算整链、验签，三项全过才通过。 */
    public VerifyVo verify(Long entryId) {
        KgfLedgerEntry entry = ledger.find(entryId);
        if (entry == null) {
            throw new ServiceException("存证不存在");
        }
        LedgerChain.Result result = ledger.verifyChain(entryId);

        boolean contentOk = false;
        String courseTitle = "";
        String courseStatus = "";
        String note = "";
        String licenseOrderNo = "";
        if (KgfOrderService.LICENSE_OBJECT_TYPE.equals(entry.getObjectType()) && entry.getObjectId() != null) {
            // 授权存证：内容是订单保存的授权内容原文；核验 = 对原文重算哈希，并核对原文与订单字段一致
            KgfOrder order = TenantHelper.ignore(() -> orderMapper.selectById(entry.getObjectId()));
            courseStatus = VerifyVo.STATUS_LICENSE;
            if (order != null && order.getLicenseJson() != null) {
                courseTitle = order.getCourseTitle() == null ? "" : order.getCourseTitle();
                licenseOrderNo = order.getOrderNo();
                note = "授权证书：订单 " + order.getOrderNo() + "，被授权方 " + order.getBuyerName();
                contentOk = LedgerCrypto.sha256Hex(order.getLicenseJson()).equals(entry.getContentHash())
                    && LicenseContent.matches(order.getLicenseJson(), order.getOrderNo(), order.getOrderType(),
                        order.getCourseId() == null ? 0 : order.getCourseId(), order.getBuyerName(),
                        order.getAmountFen() == null ? -1 : order.getAmountFen());
            }
        } else if (KgfPublishPipeline.OBJECT_TYPE.equals(entry.getObjectType()) && entry.getObjectId() != null) {
            KgfCourse course = courseById(entry.getObjectId());
            if (course == null) {
                // 课程只有在没有订单时才能删除；存证链条目永不删除，这里只能说明课程已不在
                courseStatus = VerifyVo.STATUS_DELETED;
                note = VerifyVo.NOTE_DELETED;
            } else if (KgfCourse.PUBLISHED.equals(course.getStatus()) || KgfCourse.OFFLINE.equals(course.getStatus())) {
                courseTitle = course.getTitle();
                courseStatus = course.getStatus();
                if (KgfCourse.OFFLINE.equals(course.getStatus())) {
                    note = VerifyVo.NOTE_OFFLINE;
                }
                List<KgfLesson> zhLessons = TenantHelper.ignore(() -> lessonMapper.selectList(
                    new LambdaQueryWrapper<KgfLesson>()
                        .eq(KgfLesson::getCourseId, course.getId())
                        .eq(KgfLesson::getLang, "zh")
                        .orderByAsc(KgfLesson::getSeq)));
                contentOk = CanonicalJson.contentHash(course, zhLessons).equals(entry.getContentHash());
            }
        }
        boolean passed = contentOk && result.chain() && result.signature();
        return new VerifyVo(VerifyVo.EntryVo.from(entry), new VerifyVo.ChecksVo(contentOk, result.chain(), result.signature()),
            passed, courseTitle, ledger.publicKeyBase64(), courseStatus, note, licenseOrderNo);
    }

    /** 不限状态的课程（核验用：已下架的课程仍可核验）；不存在返回 null。 */
    private KgfCourse courseById(Long id) {
        return id == null ? null : TenantHelper.ignore(() -> courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
            .eq(KgfCourse::getId, id)));
    }

    private boolean isOffline(Long id) {
        return id != null && TenantHelper.ignore(() -> courseMapper.selectCount(new LambdaQueryWrapper<KgfCourse>()
            .eq(KgfCourse::getId, id)
            .eq(KgfCourse::getStatus, KgfCourse.OFFLINE))) > 0;
    }

    private KgfCourse publishedCourse(Long id) {
        return id == null ? null : TenantHelper.ignore(() -> {
            KgfCourse course = courseMapper.selectOne(new LambdaQueryWrapper<KgfCourse>()
                .eq(KgfCourse::getId, id)
                .eq(KgfCourse::getStatus, KgfCourse.PUBLISHED));
            if (course != null) requirePublicVoice(course);
            return course;
        });
    }

    private void requirePublicVoice(KgfCourse course) {
        mediaAssets.requireReadyForStoredCourse(course);
        if (KgfAudioService.voiceProfileId(course).startsWith("personal:")) voiceResolver.forCourse(course, "zh");
    }

    private static List<SubtitleSplitter.Line> subtitlesOf(String subtitleJson) {
        List<SubtitleSplitter.Line> lines = new ArrayList<>();
        for (JsonNode node : CourseJson.readArray(subtitleJson)) {
            lines.add(new SubtitleSplitter.Line(Texts.stripSourceAnchors(node.path("text").asText("")), node.path("startMs").asLong(),
                node.path("endMs").asLong()));
        }
        return lines;
    }
}
