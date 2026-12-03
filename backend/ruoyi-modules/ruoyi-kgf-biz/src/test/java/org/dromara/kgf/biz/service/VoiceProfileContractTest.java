package org.dromara.kgf.biz.service;

import org.dromara.kgf.biz.domain.KgfVoiceProfile;
import org.dromara.kgf.biz.domain.vo.VoiceProfileVo;
import org.dromara.kgf.biz.controller.KgfVoiceProfileController;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.springframework.web.bind.annotation.PostMapping;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class VoiceProfileContractTest {
    @Test
    void publicDtoNeverContainsSupplierIdsAndUsesLosslessStringIds() {
        KgfVoiceProfile profile = new KgfVoiceProfile();
        profile.setId(Long.MAX_VALUE);
        profile.setAssetId(Long.MAX_VALUE - 1);
        profile.setAssetVersion(2);
        profile.setProviderFileId(7654321L);
        profile.setProviderVoiceId("private-provider-id");
        profile.setLabel("本人声音");
        profile.setStatus("ready");
        profile.setProvider("minimax");
        profile.setCleanupStatus("not_required");
        VoiceProfileVo dto = VoiceProfileVo.from(profile, true, "");
        assertEquals(String.valueOf(Long.MAX_VALUE), dto.id());
        assertFalse(dto.canRetry());
        assertFalse(dto.toString().contains("private-provider-id"));
        assertFalse(dto.toString().contains("7654321"));
    }

    @Test void retryEndpointRequiresPublishPermissionAndUsesExplicitPost() throws Exception {
        var retry = KgfVoiceProfileController.class.getMethod("retry", Long.class);
        assertArrayEquals(new String[]{"/{id}/retry"}, retry.getAnnotation(PostMapping.class).value());
        assertArrayEquals(new String[]{"kgf:course:publish"}, retry.getAnnotation(SaCheckPermission.class).value());
    }
}
