package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

import java.util.Date;

/** 本人声音档案；远端资源编号仅在后端持久化，不直接序列化为公开 DTO。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_voice_profile")
public class KgfVoiceProfile extends TenantEntity {
    @TableId("id")
    private Long id;
    private Long ownerId;
    private Long assetId;
    private Integer assetVersion;
    private Long consentId;
    private String label;
    private String provider;
    private String status;
    private String requestId;
    private String consentPolicyVersion;
    private String consentEvidenceHash;
    private Date externalConsentedAt;
    private Long providerFileId;
    private String providerVoiceId;
    private Boolean cloneSubmitted;
    private Date providerVoiceDeletedAt;
    private Date providerFileDeletedAt;
    private Long jobId;
    private String errorCode;
    private String errorMessage;
    private String cleanupStatus;
    private Date leaseExpiresAt;
    private Date revokedAt;
}
