package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfMediaAsset;

import java.util.Date;

/** 真人资产概要；刻意不返回私有对象键。 */
public record MediaAssetVo(Long id, Long ownerId, String kind, String displayName, String contentType,
                           String status, Long consentId, Integer version, Long fileSize, Long durationSeconds,
                           Date createTime, Date updateTime, boolean objectRetained) {

    public static MediaAssetVo from(KgfMediaAsset asset) {
        return new MediaAssetVo(asset.getId(), asset.getOwnerId(), asset.getKind(), asset.getDisplayName(),
            asset.getContentType(), asset.getStatus(), asset.getConsentId(), asset.getVersion(), asset.getFileSize(),
            asset.getDurationSeconds(),
            asset.getCreateTime(), asset.getUpdateTime(), asset.getObjectKey() != null
                && !asset.getObjectKey().isBlank() && !asset.getObjectKey().contains("/stub/"));
    }
}
