package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.kgf.ai.minimax.VoiceCatalogClient;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfCourseAssetRef;
import org.dromara.kgf.biz.domain.KgfVoiceProfile;
import org.dromara.kgf.biz.mapper.KgfCourseAssetRefMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class VoiceResolverTest {
    private final KgfVoiceProfileService profiles = mock(KgfVoiceProfileService.class);
    private final VoiceCatalogClient catalog = mock(VoiceCatalogClient.class);
    private final KgfMediaAssetService assets = mock(KgfMediaAssetService.class);
    private final KgfCourseAssetRefMapper refs = mock(KgfCourseAssetRefMapper.class);
    private final KgfVoiceResolver resolver = new KgfVoiceResolver(profiles, catalog, assets, refs);

    @Test void sameTenantManagerCanSelectSystemVoicesForAnotherOwnersCourse() {
        TenantTestSupport.withoutTenancy();
        try (var login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            login.when(LoginHelper::getUserId).thenReturn(99L);
            KgfCourse course = new KgfCourse(); course.setTenantId("000000"); course.setCreateBy(100L);
            when(catalog.list()).thenReturn(List.of(new VoiceCatalogClient.VoiceCatalogItem("system-one", "平台声音", "system")));
            assertEquals("male-default", resolver.forCurrentCourse(course, "male-default", "zh").id());
            assertEquals("system-one", resolver.forCurrentCourse(course, "system-one", "zh").providerVoiceId());
            verifyNoInteractions(profiles, assets, refs);
        }
    }

    @Test void sameTenantManagerCannotSelectPersonalVoiceForAnotherOwnersCourse() {
        TenantTestSupport.withoutTenancy();
        try (var login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            login.when(LoginHelper::getUserId).thenReturn(99L);
            KgfCourse course = new KgfCourse(); course.setTenantId("000000"); course.setCreateBy(100L);
            assertThrows(ServiceException.class, () -> resolver.forCurrentCourse(course, "personal:3", "zh"));
            assertThrows(ServiceException.class, () -> resolver.forCurrentCourse(course, " personal:3 ", "zh"));
            verifyNoInteractions(profiles, catalog, assets, refs);
        }
    }

    @Test void ownerMustStillPassPersonalProfileOwnershipAndConsentValidation() {
        TenantTestSupport.withoutTenancy();
        try (var login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            login.when(LoginHelper::getUserId).thenReturn(99L);
            KgfCourse course = new KgfCourse(); course.setTenantId("000000"); course.setCreateBy(99L);
            when(profiles.requireUsable(3L, "000000", 99L)).thenThrow(new ServiceException("本人音色不存在或授权已失效"));
            assertThrows(ServiceException.class, () -> resolver.forCurrentCourse(course, "personal:3", "zh"));
            verify(profiles).requireUsable(3L, "000000", 99L);
            verifyNoInteractions(catalog, assets, refs);
        }
    }

    @Test void crossTenantCourseRejectsSystemAndPersonalVoicesBeforeResolution() {
        TenantTestSupport.withoutTenancy();
        try (var login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            login.when(LoginHelper::getUserId).thenReturn(99L);
            KgfCourse course = new KgfCourse(); course.setTenantId("another-tenant"); course.setCreateBy(99L);
            assertThrows(ServiceException.class, () -> resolver.forCurrentCourse(course, "male-default", "zh"));
            assertThrows(ServiceException.class, () -> resolver.forCurrentCourse(course, "personal:3", "zh"));
            verifyNoInteractions(profiles, catalog, assets, refs);
        }
    }

    @Test void accountCloneIdsAndArbitraryStringsNeverPassTheSystemAllowlist() {
        when(catalog.list()).thenReturn(List.of(new VoiceCatalogClient.VoiceCatalogItem("system-one", "平台声音", "system"),
            new VoiceCatalogClient.VoiceCatalogItem("account-clone", "另一用户", "voice_cloning")));
        assertEquals("system-one", resolver.resolve("system-one", "zh", "t", 9L).providerVoiceId());
        assertThrows(ServiceException.class, () -> resolver.resolve("account-clone", "zh", "t", 9L));
        assertThrows(ServiceException.class, () -> resolver.resolve("arbitrary", "zh", "t", 9L));
    }

    @Test void backgroundCourseMustMatchThePersonalProfileSourceBinding() {
        MpTestSupport.initTables(KgfCourseAssetRef.class);
        KgfVoiceProfile p = new KgfVoiceProfile(); p.setId(3L); p.setAssetId(10L); p.setAssetVersion(2); p.setConsentId(11L);
        p.setProviderVoiceId("KgfProvider03");
        when(profiles.requireUsable(3L, "tenant", 99L)).thenReturn(p);
        KgfCourse course = new KgfCourse(); course.setId(5L); course.setTenantId("tenant"); course.setCreateBy(99L);
        course.setExtJson("{\"voiceProfileId\":\"personal:3\"}");
        when(refs.selectOne(any())).thenReturn(null);
        assertThrows(ServiceException.class, () -> resolver.forCourse(course, "zh"));
        KgfCourseAssetRef ref = new KgfCourseAssetRef(); ref.setTenantId("tenant"); ref.setCourseId(5L);
        ref.setAssetId(10L); ref.setAssetVersion(2); ref.setStatus("active"); ref.setRole("voice");
        when(refs.selectOne(any())).thenReturn(ref);
        assertEquals("KgfProvider03", resolver.forCourse(course, "zh").providerVoiceId());
        verify(profiles, times(2)).requireUsable(3L, "tenant", 99L);
        ref.setAssetVersion(1);
        assertThrows(ServiceException.class, () -> resolver.forCourse(course, "zh"));
    }

    @Test void removingPersonalVoiceUsesExistingUnbindPath() {
        KgfCourse course = new KgfCourse(); course.setId(5L); course.setExtJson("{\"voiceProfileId\":\"personal:3\"}");
        resolver.bindConfirmed(course, resolver.resolve("male-default", "zh", "tenant", 99L));
        verify(assets).unbindCourseAsset(5L, "voice");
    }

    @Test void revokedProfileCannotBeBoundAfterAnEarlierSuccessfulPreview() {
        KgfCourse course = new KgfCourse(); course.setId(5L); course.setTenantId("t"); course.setCreateBy(99L);
        var selection = new KgfVoiceResolver.Selection("personal:3", "provider", 3L, 10L, 1, 11L);
        when(profiles.requireUsableLocked(3L, "t", 99L)).thenThrow(new ServiceException("已撤回"));
        assertThrows(ServiceException.class, () -> resolver.bindConfirmed(course, selection));
        verifyNoInteractions(assets);
    }
}
