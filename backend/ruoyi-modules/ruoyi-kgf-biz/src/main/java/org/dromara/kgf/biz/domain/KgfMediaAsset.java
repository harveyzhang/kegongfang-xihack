package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

/**
 * 真人讲师资产的元数据。原始媒体始终保存在私有对象存储，数据库只保存校验摘要和引用。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_media_asset")
public class KgfMediaAsset extends TenantEntity {

    public static final String AVATAR = "avatar";
    public static final String VOICE = "voice";

    public static final String UPLOADED = "uploaded";
    public static final String CONSENT_PENDING = "consent_pending";
    public static final String PROCESSING = "processing";
    public static final String READY = "ready";
    public static final String REVOKED = "revoked";
    public static final String DELETED = "deleted";
    public static final String FAILED = "failed";

    @TableId(value = "id")
    private Long id;
    private Long ownerId;
    private String kind;
    private String displayName;
    /** 私有对象存储键；不向前端返回 URL，也不保存原始媒体内容。 */
    private String objectKey;
    private String contentType;
    private String sha256;
    private Long fileSize;
    private Long durationSeconds;
    private String status;
    private Long consentId;
    private Integer version;
}
