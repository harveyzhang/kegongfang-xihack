package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfVoiceProfile;

import java.util.Date;

public record VoiceProfileVo(String id, String assetId, Integer assetVersion, String label, String provider,
                             String status, boolean canUse, boolean canRetry, String errorMessage, String cleanupStatus, Date createdAt) {
    public static VoiceProfileVo from(KgfVoiceProfile profile, boolean canUse, String reason) {
        return from(profile, canUse, false, reason);
    }

    public static VoiceProfileVo from(KgfVoiceProfile profile, boolean canUse, boolean canRetry, String reason) {
        return new VoiceProfileVo(String.valueOf(profile.getId()), String.valueOf(profile.getAssetId()),
            profile.getAssetVersion(), profile.getLabel(), profile.getProvider(), profile.getStatus(), canUse, canRetry,
            reason == null ? "" : reason, profile.getCleanupStatus(), profile.getCreateTime());
    }
}
