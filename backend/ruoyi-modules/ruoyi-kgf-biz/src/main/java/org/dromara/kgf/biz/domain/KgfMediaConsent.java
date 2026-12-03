package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

import java.util.Date;

/** 真人资产授权记录；撤回时间只前进不回退。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_media_consent")
public class KgfMediaConsent extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Long assetId;
    private Long subjectId;
    private String scope;
    private String purpose;
    private Date expiresAt;
    private Date revokedAt;
    private String policyVersion;
    private String evidenceHash;
}
