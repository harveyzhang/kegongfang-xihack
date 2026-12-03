package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfMediaAudit;

import java.util.Date;

public record MediaAuditVo(Long id, Long assetId, String action, Long actorId, String fromStatus,
                           String toStatus, Date createTime) {

    public static MediaAuditVo from(KgfMediaAudit audit) {
        return new MediaAuditVo(audit.getId(), audit.getAssetId(), audit.getAction(), audit.getActorId(),
            audit.getFromStatus(), audit.getToStatus(), audit.getCreateTime());
    }
}
