package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/** 真人资产不可逆审计事件；不写入对象存储地址、媒体内容或凭据。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_media_audit")
public class KgfMediaAudit extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Long assetId;
    private String action;
    private Long actorId;
    private String fromStatus;
    private String toStatus;
    private String idempotencyKey;
    private String detailsJson;
}
