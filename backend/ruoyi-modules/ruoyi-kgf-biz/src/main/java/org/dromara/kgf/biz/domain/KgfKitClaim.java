package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 网点领取实训包的记录：同一网点对同一实训包只记一次。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_kit_claim")
public class KgfKitClaim extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Long kitId;
    private Long outletChannelId;
    private Long claimedBy;
}
