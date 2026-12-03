package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

import java.util.Date;

/** 课程。JSON 列在实体里是 JSON 文本（String）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_course")
public class KgfCourse extends TenantEntity {

    public static final String GENERATING = "generating";
    public static final String REVIEW = "review";
    public static final String PUBLISHING = "publishing";
    public static final String PUBLISHED = "published";
    /** 已下架：公开页提示「课程已下架」，存证、订单、结算全部保留；可以重新上架。 */
    public static final String OFFLINE = "offline";
    public static final String FAILED = "failed";

    @TableId(value = "id")
    private Long id;
    private Long sourceDocId;
    private String title;
    private String summary;
    private String status;
    private String step;
    private String errorMsg;
    private Integer priceFen;
    private Long avatarMediaId;
    private String cardsJson;
    private String evalJson;
    private String complianceJson;
    /** '1' 表示发布前须人工确认。 */
    private String flagged;
    private Integer version;
    private String reviewedBy;
    private Date reviewedAt;
    private Date publishedAt;
    private Long ledgerEntryId;
    /** 扩展：i18n（英日课程标题与简介）、tamper（篡改演示保存的原字）。 */
    private String extJson;
}
