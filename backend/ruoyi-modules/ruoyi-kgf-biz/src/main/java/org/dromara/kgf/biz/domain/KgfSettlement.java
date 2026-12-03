package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 结算明细：订单按当时生效的规则拆给各方，之后不随规则变更。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_settlement")
public class KgfSettlement extends TenantEntity {

    public static final String CREATOR = "creator";
    public static final String PLATFORM = "platform";
    public static final String OUTLET = "outlet";
    public static final String PROMOTER = "promoter";

    @TableId(value = "id")
    private Long id;
    private Long orderId;
    private String partyType;
    /** 创作者为用户 ID，达人 / 网点为渠道 ID，平台为 platform。 */
    private String partyRef;
    private Integer amountFen;
    private Integer ruleVersion;
}
