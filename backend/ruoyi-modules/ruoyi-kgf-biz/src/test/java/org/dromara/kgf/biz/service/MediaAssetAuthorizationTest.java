package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.domain.*;
import org.dromara.kgf.biz.domain.bo.MediaConsentBo;
import org.dromara.kgf.biz.mapper.*;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 在启用租户的服务调用上验证授权边界；不连接数据库或供应商。 */
@Tag("dev")
class MediaAssetAuthorizationTest {
    private final KgfMediaAssetMapper assets = mock(KgfMediaAssetMapper.class);
    private final KgfMediaConsentMapper consents = mock(KgfMediaConsentMapper.class);
    private final KgfCourseAssetRefMapper refs = mock(KgfCourseAssetRefMapper.class);
    private final KgfCourseMapper courses = mock(KgfCourseMapper.class);
    private final KgfMediaJobMapper jobs = mock(KgfMediaJobMapper.class);
    private final KgfMediaAuditMapper audits = mock(KgfMediaAuditMapper.class);
    private final KgfMediaObjectStore store = mock(KgfMediaObjectStore.class);
    private final KgfMediaInspector inspector = mock(KgfMediaInspector.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private MockedStatic<LoginHelper> login;
    private MockedStatic<TenantHelper> tenancy;
    private KgfMediaAssetService service;
    private KgfMediaAsset asset;
    private KgfMediaConsent consent;
    private KgfCourse course;

    @BeforeAll
    static void tables() {
        MpTestSupport.initTables(KgfMediaAsset.class, KgfMediaConsent.class, KgfCourseAssetRef.class, KgfCourse.class, KgfMediaAudit.class, KgfMediaJob.class);
    }

    @BeforeEach
    void setup() {
        login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        login.when(LoginHelper::getUserId).thenReturn(99L);
        tenancy = mockStatic(TenantHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        tenancy.when(TenantHelper::isEnable).thenReturn(true);
        tenancy.when(TenantHelper::getTenantId).thenReturn("tenant-a");
        asset = new KgfMediaAsset();
        asset.setId(10L);
        asset.setOwnerId(99L);
        asset.setTenantId("tenant-a");
        asset.setKind(KgfMediaAsset.AVATAR);
        asset.setStatus(KgfMediaAsset.READY);
        asset.setVersion(1);
        asset.setConsentId(77L);
        asset.setObjectKey("kgf/media-assets/tenant-a/99/avatar.jpg");
        asset.setContentType("image/jpeg");
        asset.setFileSize(100L);
        asset.setSha256("a".repeat(64));
        consent = new KgfMediaConsent();
        consent.setId(77L);
        consent.setAssetId(10L);
        consent.setTenantId("tenant-a");
        consent.setSubjectId(99L);
        consent.setScope("课程讲解");
        consent.setPurpose("课程发布");
        consent.setPolicyVersion("kgf-media-consent-v1");
        course = new KgfCourse();
        course.setId(100L);
        course.setTenantId("tenant-a");
        course.setCreateBy(99L);
        course.setStatus(KgfCourse.REVIEW);
        when(assets.selectById(any(Serializable.class))).thenReturn(asset);
        when(assets.selectOne(any())).thenReturn(asset);
        when(consents.selectById(any(Serializable.class))).thenReturn(consent);
        when(courses.selectById(any(Serializable.class))).thenReturn(course);
        when(courses.selectOne(any())).thenReturn(course);
        when(courses.update(any(), any())).thenReturn(1);
        when(refs.update(any(), any())).thenReturn(1);
        doAnswer(inv -> {
            inv.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());
        service = new KgfMediaAssetService(assets, consents, jobs, audits, store, refs, courses, tx, inspector, mock(org.springframework.context.ApplicationEventPublisher.class), mock(org.springframework.beans.factory.ObjectProvider.class));
        when(audits.selectCount(any())).thenReturn(1L);
        when(jobs.selectCount(any())).thenReturn(1L);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "enabled", true);
    }

    @AfterEach
    void closeContexts() {
        if (login != null) login.close();
        if (tenancy != null) tenancy.close();
    }

    @Test
    void invalidatedBindingMustNotSilentlyBecomePlatformDefault() {
        KgfCourseAssetRef ref = ref(KgfCourseAssetRef.INVALIDATED);
        when(refs.selectList(any())).thenAnswer(inv -> {
            Wrapper<KgfCourseAssetRef> query = inv.getArgument(0);
            return query.getSqlSegment().contains("status =") ? List.of() : List.of(ref);
        });
        assertThrows(ServiceException.class, () -> service.requireReadyForCourse(100L));
    }

    @Test
    void noBindingsRetainPlatformDefault() {
        when(refs.selectList(any())).thenReturn(List.of());
        assertDoesNotThrow(() -> service.requireReadyForCourse(100L));
        verifyNoInteractions(assets, consents);
    }

    @Test
    void changingAnInvalidatedSlotReusesTheUniqueRow() {
        KgfCourseAssetRef previous = ref(KgfCourseAssetRef.INVALIDATED);
        previous.setAssetId(9L);
        when(refs.selectOne(any())).thenAnswer(inv -> {
            Wrapper<KgfCourseAssetRef> query = inv.getArgument(0);
            return query.getSqlSegment().contains("status =") ? null : previous;
        });
        when(refs.insert(any(KgfCourseAssetRef.class)))
            .thenThrow(new org.springframework.dao.DuplicateKeyException("course role already exists"));
        var bound = service.bindCourseAsset(100L, 10L, "avatar");
        assertEquals(previous.getId(), bound.id());
        assertEquals(10L, bound.assetId());
        assertEquals(KgfCourseAssetRef.ACTIVE, bound.status());
        verify(refs, never()).insert(any(KgfCourseAssetRef.class));
    }

    @Test
    void assetKindMustMatchCourseRole() {
        assertThrows(ServiceException.class, () -> service.bindCourseAsset(100L, 10L, "voice"));
        verify(refs, never()).insert(any(KgfCourseAssetRef.class));
    }

    @Test
    void videoVoiceBindingIsOnlyAvailableThroughTheProfileConfirmationPath() {
        asset.setContentType("video/mp4");
        assertThrows(ServiceException.class, () -> service.bindCourseAsset(100L, 10L, "voice"));
        var bound = service.bindVoiceProfileSource(100L, 10L);
        assertEquals("voice", bound.role());
        assertEquals(10L, bound.assetId());
        KgfCourseAssetRef stored = ref("active"); stored.setRole("voice");
        when(refs.selectList(any())).thenReturn(List.of(stored));
        assertDoesNotThrow(() -> service.requireReadyForCourse(100L));
        consent.setRevokedAt(new java.util.Date());
        assertThrows(ServiceException.class, () -> service.requireReadyForCourse(100L));
    }

    @Test
    void publishedCourseBindingsCannotBeChanged() {
        course.setStatus(KgfCourse.PUBLISHED);
        assertThrows(ServiceException.class, () -> service.bindCourseAsset(100L, 10L, "avatar"));
    }

    @Test
    void readyConsentRetryStillRequiresTheActualSubject() {
        MediaConsentBo request = request();
        request.setSubjectId(100L);
        assertThrows(ServiceException.class, () -> service.consent(10L, request));
    }

    @Test
    void readyConsentRetryCannotReviveAnExpiredAuthorization() {
        consent.setExpiresAt(new Date(0));
        assertThrows(ServiceException.class, () -> service.consent(10L, request()));
        verify(consents, never()).insert(any(KgfMediaConsent.class));
    }

    @Test
    void previewExpiresWithinShortConsentInsteadOfAlwaysGrantingTwoMinutes() {
        consent.setExpiresAt(Date.from(java.time.Instant.now().plusMillis(5500)));
        java.time.Instant before = java.time.Instant.now();
        var preview = service.preview(10L);
        java.time.Instant after = java.time.Instant.now();
        var ttl = org.mockito.ArgumentCaptor.forClass(java.time.Duration.class);
        verify(store).presignGet(eq(asset.getObjectKey()), ttl.capture());
        assertTrue(ttl.getValue().toSeconds() >= 1 && ttl.getValue().toSeconds() <= 5);
        assertFalse(preview.expiresAt().isAfter(consent.getExpiresAt().toInstant()));
        assertFalse(preview.expiresAt().isBefore(before.plus(ttl.getValue())));
        assertFalse(preview.expiresAt().isAfter(after.plus(ttl.getValue())));
    }

    @Test
    void previewIsNotSignedWhenConsentHasLessThanOneSecondLeft() {
        consent.setExpiresAt(Date.from(java.time.Instant.now().plusMillis(500)));
        assertThrows(ServiceException.class, () -> service.preview(10L));
        verify(store, never()).presignGet(any(), any());
    }

    @Test
    void consentMustBelongToTheAssetTenantAndOwner() {
        consent.setAssetId(11L);
        assertThrows(ServiceException.class, () -> service.requireReady(10L));
        consent.setAssetId(10L);
        consent.setTenantId("tenant-b");
        assertThrows(ServiceException.class, () -> service.requireReady(10L));
        consent.setTenantId("tenant-a");
        consent.setSubjectId(98L);
        assertThrows(ServiceException.class, () -> service.requireReady(10L));
    }

    @Test
    void missingActorAndMissingAssetOwnerFailClosed() {
        login.when(LoginHelper::getUserId).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.get(10L));
        login.when(LoginHelper::getUserId).thenReturn(99L);
        asset.setOwnerId(null);
        assertThrows(ServiceException.class, () -> service.get(10L));
    }

    @Test
    void otherTenantAndOtherCourseOwnerAreRejectedByServiceCalls() {
        asset.setTenantId("tenant-b");
        assertThrows(ServiceException.class, () -> service.get(10L));
        asset.setTenantId("tenant-a");
        course.setCreateBy(98L);
        assertThrows(ServiceException.class, () -> service.bindCourseAsset(100L, 10L, "avatar"));
        course.setCreateBy(99L);
        tenancy.when(TenantHelper::getTenantId).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.courseAssets(100L));
    }

    @Test
    void activeBindingsRequireTheSameAuthorizedVersion() {
        KgfCourseAssetRef ref = ref(KgfCourseAssetRef.ACTIVE);
        when(refs.selectList(any())).thenReturn(List.of(ref));
        asset.setVersion(2);
        assertThrows(ServiceException.class, () -> service.requireReadyForCourse(100L));
        asset.setVersion(1);
        consent.setExpiresAt(new Date(0));
        assertThrows(ServiceException.class, () -> service.requireReadyForCourse(100L));
    }

    @Test
    void disabledFeatureNeverReadsUnmigratedTablesAndExplainsUnavailableApi() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "enabled", false);
        assertDoesNotThrow(() -> service.requireReadyForCourse(100L));
        assertDoesNotThrow(() -> service.requireReadyForStoredCourse(course));
        assertDoesNotThrow(() -> service.requireReadyForCourseLocked(100L));
        ServiceException error = assertThrows(ServiceException.class, service::list);
        assertTrue(error.getMessage().contains("尚未启用"));
        verifyNoInteractions(assets, refs, consents, jobs, audits);
    }

    @Test
    void configurationStatusIsReadableWhileDisabledWithoutAnyDatabaseOrStorageAccess() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "enabled", false);
        assertFalse(service.status().enabled());
        assertTrue(service.status().reason().contains("尚未启用"));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "enabled", true);
        assertTrue(service.status().enabled());
        assertFalse(service.status().reason().contains("验收通过"));
        verifyNoInteractions(assets, refs, consents, jobs, audits, courses, store, inspector, tx);
    }

    @Test
    void statusEndpointHasTheSamePermissionAsAssetListing() throws Exception {
        var controller = new org.dromara.kgf.biz.controller.KgfMediaAssetController(service);
        var type = org.dromara.kgf.biz.controller.KgfMediaAssetController.class;
        var annotation = cn.dev33.satoken.annotation.SaCheckPermission.class;
        assertArrayEquals(type.getMethod("list").getAnnotation(annotation).value(), type.getMethod("status").getAnnotation(annotation).value());
        assertArrayEquals(new String[]{"/status"}, type.getMethod("status")
            .getAnnotation(org.springframework.web.bind.annotation.GetMapping.class).value());
        assertEquals(service.status(), controller.status().getData());
        verifyNoInteractions(assets, refs, consents, jobs, audits, courses, store, inspector, tx);
    }

    @Test
    void disablingFeatureCannotBypassCourseMarkerWithoutReadingAssetTables() {
        course.setExtJson("{\"mediaAssetRefsPresent\":true,\"backgroundMusic\":{\"mediaId\":\"20\"}}");
        org.springframework.test.util.ReflectionTestUtils.setField(service, "enabled", false);
        assertThrows(ServiceException.class, () -> service.requireReadyForCourse(100L));
        assertThrows(ServiceException.class, () -> service.requireReadyForStoredCourse(course));
        assertThrows(ServiceException.class, () -> service.requireReadyForCourseLocked(100L));
        verifyNoInteractions(assets, refs, consents, jobs, audits);
    }

    @Test
    void bindingIncludingIdempotentBindingPersistsCourseMarker() {
        when(refs.selectOne(any())).thenReturn(ref(KgfCourseAssetRef.ACTIVE));
        service.bindCourseAsset(100L, 10L, "avatar");
        var marker = org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(courses).update(any(), marker.capture());
        assertTrue(marker.getValue().getSqlSet().contains("JSON_SET"));
        assertTrue(marker.getValue().getSqlSet().contains("'$.mediaAssetRefsPresent'"));
        assertTrue(marker.getValue().getParamNameValuePairs().containsValue("true"));
        verify(refs, never()).insert(any(KgfCourseAssetRef.class));
    }

    @Test
    void unbindingRetainsMarkerUntilTheFinalSlotIncludingInvalidatedSlotsIsGone() {
        when(refs.selectOne(any())).thenReturn(ref(KgfCourseAssetRef.INVALIDATED));
        when(refs.selectCount(any())).thenReturn(1L, 0L);
        service.unbindCourseAsset(100L, "avatar");
        service.unbindCourseAsset(100L, "voice");
        var markers = org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(courses, times(2)).update(any(), markers.capture());
        assertTrue(markers.getAllValues().get(0).getSqlSet().contains("JSON_SET"));
        assertTrue(markers.getAllValues().get(1).getSqlSet().contains("JSON_REMOVE"));
        for (var update : markers.getAllValues()) assertTrue(update.getSqlSet().contains("'$.mediaAssetRefsPresent'"));
        var counts = org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(refs, times(2)).selectCount(counts.capture());
        for (var query : counts.getAllValues()) assertFalse(query.getSqlSegment().contains("status ="));
    }

    @Test
    void readyConsentIsIdempotentOnlyForTheSameRequest() {
        assertEquals(KgfMediaAsset.READY, service.consent(10L, request()).status());
        verify(consents, never()).insert(any(KgfMediaConsent.class));
        MediaConsentBo changed = request();
        changed.setScope("任意使用");
        assertThrows(ServiceException.class, () -> service.consent(10L, changed));
    }

    @Test
    void bindingAndConsentReadTheLockedCurrentAssetNotAnEarlierReadySnapshot() {
        KgfMediaAsset latest = new KgfMediaAsset();
        org.springframework.beans.BeanUtils.copyProperties(asset, latest);
        latest.setStatus(KgfMediaAsset.REVOKED);
        when(assets.selectOne(any())).thenReturn(latest);
        assertThrows(ServiceException.class, () -> service.bindCourseAsset(100L, 10L, "avatar"));
        assertThrows(ServiceException.class, () -> service.consent(10L, request()));
        verify(refs, never()).insert(any(KgfCourseAssetRef.class));
        verify(consents, never()).insert(any(KgfMediaConsent.class));
    }

    @Test
    void explicitUnbindRemovesInvalidatedSlotAndAllowsDefaultAgain() {
        KgfCourseAssetRef ref = ref(KgfCourseAssetRef.INVALIDATED);
        when(refs.selectOne(any())).thenReturn(ref);
        when(refs.selectList(any())).thenReturn(List.of(ref));
        doAnswer(inv -> {
            when(refs.selectOne(any())).thenReturn(null);
            when(refs.selectList(any())).thenReturn(List.of());
            return 1;
        }).when(refs).delete(any(Wrapper.class));
        service.unbindCourseAsset(100L, "avatar");
        service.unbindCourseAsset(100L, "avatar");
        assertDoesNotThrow(() -> service.requireReadyForCourse(100L));
        verify(refs, times(1)).delete(any(Wrapper.class));
        course.setStatus(KgfCourse.PUBLISHED);
        assertThrows(ServiceException.class, () -> service.unbindCourseAsset(100L, "avatar"));
    }

    @Test
    void legacyReadyAssetWithoutInspectionEvidenceCannotBypassConsentOrReadiness() {
        when(audits.selectCount(any())).thenReturn(0L);
        assertThrows(ServiceException.class, () -> service.requireReady(10L));
        assertThrows(ServiceException.class, () -> service.consent(10L, request()));
    }

    @Test
    void retryInspectsStoredBytesAndPersistsEvidenceBeforeAllowingConsent() {
        byte[] bytes = prepareRetry();
        when(audits.selectCount(any())).thenReturn(0L);
        when(inspector.inspect("avatar", "image/jpeg", bytes)).thenReturn(new KgfMediaInspector.Inspection(null));
        assertEquals(KgfMediaAsset.CONSENT_PENDING, service.retry(10L).status());
        verify(jobs).insert(any(KgfMediaJob.class));
        verify(audits, times(2)).insert(any(KgfMediaAudit.class));
    }

    @Test
    void failedRetryRetainsObjectAndRecordsFailureInsteadOfStayingProcessing() {
        byte[] bytes = prepareRetry();
        doThrow(new ServiceException("媒体文件损坏")).when(inspector).inspect("avatar", "image/jpeg", bytes);
        assertThrows(ServiceException.class, () -> service.retry(10L));
        assertEquals(KgfMediaAsset.FAILED, asset.getStatus());
        assertFalse(asset.getObjectKey().isBlank());
        verify(jobs).insert(any(KgfMediaJob.class));
        verify(store, never()).delete(any());
    }

    @Test
    void retryCannotReviveRevokedDeletedExpiredOrConcurrentlyChangedAssets() {
        for (String status : List.of(KgfMediaAsset.REVOKED, KgfMediaAsset.DELETED)) {
            asset.setStatus(status);
            assertThrows(ServiceException.class, () -> service.retry(10L));
        }
        asset.setStatus(KgfMediaAsset.READY);
        consent.setExpiresAt(new Date(0));
        assertThrows(ServiceException.class, () -> service.retry(10L));
        verifyNoInteractions(store, inspector);
        consent.setExpiresAt(null);
        byte[] bytes = prepareRetry();
        when(inspector.inspect("avatar", "image/jpeg", bytes)).thenAnswer(inv -> {
            asset.setStatus(KgfMediaAsset.REVOKED);
            return new KgfMediaInspector.Inspection(null);
        });
        assertThrows(ServiceException.class, () -> service.retry(10L));
        assertEquals(KgfMediaAsset.REVOKED, asset.getStatus());
        verify(jobs, never()).insert(any(KgfMediaJob.class));
    }

    @Test
    void failedObjectCleanupKeepsKeyAndSuccessfulRetryIsIdempotent() {
        asset.setStatus(KgfMediaAsset.DELETED);
        String key = asset.getObjectKey();
        doThrow(new IllegalStateException("storage unavailable")).doNothing().when(store).delete(key);
        assertThrows(ServiceException.class, () -> service.deleteObject(10L));
        assertEquals(key, asset.getObjectKey());
        assertFalse(service.deleteObject(10L).objectRetained());
        assertFalse(service.deleteObject(10L).objectRetained());
        verify(store, times(2)).delete(key);
        verify(audits).insert(any(KgfMediaAudit.class));
    }

    @Test
    void objectCleanupRequiresPriorSoftDeleteAndOwner() {
        assertThrows(ServiceException.class, () -> service.deleteObject(10L));
        asset.setStatus(KgfMediaAsset.DELETED);
        login.when(LoginHelper::getUserId).thenReturn(98L);
        assertThrows(ServiceException.class, () -> service.deleteObject(10L));
        verifyNoInteractions(store);
    }

    private byte[] prepareRetry() {
        byte[] bytes = "mocked inspector input".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        asset.setStatus(KgfMediaAsset.PROCESSING);
        asset.setConsentId(null);
        asset.setFileSize((long) bytes.length);
        asset.setSha256(org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex(bytes));
        when(store.get(asset.getObjectKey())).thenReturn(bytes);
        return bytes;
    }

    private KgfCourseAssetRef ref(String status) {
        KgfCourseAssetRef ref = new KgfCourseAssetRef();
        ref.setId(88L);
        ref.setTenantId("tenant-a");
        ref.setCourseId(100L);
        ref.setAssetId(10L);
        ref.setAssetVersion(1);
        ref.setRole("avatar");
        ref.setStatus(status);
        return ref;
    }

    private MediaConsentBo request() {
        MediaConsentBo request = new MediaConsentBo();
        request.setSubjectId(99L);
        request.setScope("课程讲解");
        request.setPurpose("课程发布");
        return request;
    }
}
