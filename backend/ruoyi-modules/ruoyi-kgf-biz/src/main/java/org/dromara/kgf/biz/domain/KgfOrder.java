package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 订单（模拟已付）。金额一律是整数「分」。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_order")
public class KgfOrder extends TenantEntity {

    public static final String COURSE = "course";
    public static final String ORG_LICENSE = "org_license";
    public static final String COMMERCIAL_LICENSE = "commercial_license";
    public static final String PAID = "paid";

    @TableId(value = "id")
    private Long id;
    private String orderNo;
    private String orderType;
    private Long courseId;
    /** 下单时的课程标题（快照）。 */
    private String courseTitle;
    private String trackCode;
    private Long promoterChannelId;
    private Long outletChannelId;
    private String buyerName;
    private String sessionId;
    private Integer amountFen;
    private String status;
    /** 授权类订单的存证条目。 */
    private Long ledgerEntryId;
    /** 授权内容快照：规范化 JSON 原文（TEXT 列保持字节不变，核验时重算哈希）。 */
    private String licenseJson;
}
