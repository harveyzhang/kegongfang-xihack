package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.support.CourseJson;

import java.util.Date;

/**
 * 课程全部字段（详情页用）。evalJson / complianceJson / cardsJson 是 JSON 文本；
 * 解析后的等价对象在 {@link CourseDetailVo} 的 evalReport / compliance / cards 里。
 */
public record CourseInfoVo(Long id, Long sourceDocId, String title, String summary, String status, String step,
                           String errorMsg, Integer priceFen, Long avatarMediaId, boolean flagged, Integer version,
                           String reviewedBy, Date reviewedAt, Date publishedAt, Long ledgerEntryId, Date createTime,
                           String evalJson, String complianceJson, String cardsJson, String voiceProfileId,
                           boolean voicePreviewConfirmed) {

    public static CourseInfoVo from(KgfCourse c) {
        return new CourseInfoVo(c.getId(), c.getSourceDocId(), nz(c.getTitle()), nz(c.getSummary()), c.getStatus(),
            nz(c.getStep()), nz(c.getErrorMsg()), c.getPriceFen(), c.getAvatarMediaId(), "1".equals(c.getFlagged()),
            c.getVersion(), nz(c.getReviewedBy()), c.getReviewedAt(), c.getPublishedAt(), c.getLedgerEntryId(),
            c.getCreateTime(), c.getEvalJson(), c.getComplianceJson(), c.getCardsJson(), voiceProfileId(c),
            voicePreviewConfirmed(c));
    }

    /** 旧课程 ext_json 可能为空，保持空字符串以兼容默认音色。 */
    private static String voiceProfileId(KgfCourse c) {
        var ext = CourseJson.readOrNull(c.getExtJson());
        return ext == null ? "" : nz(ext.path("voiceProfileId").asText(""));
    }

    /** 兼容旧调用方：旧版本详情没有声音档案字段。 */
    public CourseInfoVo(Long id, Long sourceDocId, String title, String summary, String status, String step,
                        String errorMsg, Integer priceFen, Long avatarMediaId, boolean flagged, Integer version,
                        String reviewedBy, Date reviewedAt, Date publishedAt, Long ledgerEntryId, Date createTime,
                        String evalJson, String complianceJson, String cardsJson) {
        this(id, sourceDocId, title, summary, status, step, errorMsg, priceFen, avatarMediaId, flagged, version,
            reviewedBy, reviewedAt, publishedAt, ledgerEntryId, createTime, evalJson, complianceJson, cardsJson, "", false);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static boolean voicePreviewConfirmed(KgfCourse c) {
        var ext = CourseJson.readOrNull(c.getExtJson());
        return ext != null && ext.path("voicePreviewConfirmed").asBoolean(false);
    }
}
