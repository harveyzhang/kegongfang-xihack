package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.VoiceCloneClient;
import org.dromara.kgf.biz.config.KgfVoiceCloneProperties;
import org.dromara.kgf.biz.domain.*;
import org.dromara.kgf.biz.domain.bo.VoiceProfileBo;
import org.dromara.kgf.biz.mapper.*;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class VoiceProfileServiceTest {
    private static final String REAL_NAME_REQUIRED = "上次复刻请求未通过 MiniMax 实名认证检查（2038）。"
        + "请确认当前 API Key 所属账号已完成实名认证，再继续原任务；素材已保留，无需重新上传。";
    private static final String PLAN_NOT_SUPPORTED = "上次复刻请求被当前订阅套餐拒绝（2061）。"
        + "请配置同一MiniMax账号下支持复刻的普通按量API Key；素材和任务已保留，无需重新上传。";
    private final KgfVoiceProfileMapper profiles = mock(KgfVoiceProfileMapper.class);
    private final KgfMediaAssetService assets = mock(KgfMediaAssetService.class);
    private final KgfMediaObjectStore store = mock(KgfMediaObjectStore.class);
    private final VoiceCloneClient client = mock(VoiceCloneClient.class);
    private final VoiceCloneAudioPreparer preparer = mock(VoiceCloneAudioPreparer.class);
    private final KgfVoiceProfileAvailability availability = mock(KgfVoiceProfileAvailability.class);
    private final KgfVoiceCloneProperties properties = new KgfVoiceCloneProperties();
    private final KgfMediaJobMapper jobs = mock(KgfMediaJobMapper.class);
    private final KgfMediaAuditMapper audits = mock(KgfMediaAuditMapper.class);
    private final KgfCourseAssetRefMapper refs = mock(KgfCourseAssetRefMapper.class);
    private final KgfCourseMapper courses = mock(KgfCourseMapper.class);
    private final KgfPipelineRunner runner = mock(KgfPipelineRunner.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final Map<Long, KgfVoiceProfile> rows = new HashMap<>();
    private final List<Runnable> pending = new ArrayList<>();
    private KgfVoiceProfileService service;
    private KgfMediaAsset source;
    private MockedStatic<LoginHelper> login;

    @BeforeEach
    void setup() {
        TenantTestSupport.withoutTenancy();
        MpTestSupport.initTables(KgfVoiceProfile.class, KgfMediaJob.class, KgfMediaAudit.class, KgfCourseAssetRef.class, KgfCourse.class);
        login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        login.when(LoginHelper::getUserId).thenReturn(99L);
        properties.setEnabled(true);
        when(availability.hasSchema()).thenReturn(true);
        when(availability.capabilities()).thenReturn(new KgfVoiceProfileAvailability.Capabilities(true, true, "ready", "",
            KgfVoiceProfileService.CONSENT_POLICY_VERSION, KgfVoiceProfileService.CONSENT_STATEMENT, 300, 10, 3));
        source = new KgfMediaAsset();
        source.setId(10L); source.setTenantId("000000"); source.setOwnerId(99L); source.setVersion(1);
        source.setConsentId(7L); source.setStatus("ready"); source.setKind("voice"); source.setContentType("audio/wav");
        source.setObjectKey("kgf/media-assets/test.wav"); source.setFileSize(3L);
        source.setSha256(LedgerCrypto.sha256Hex(new byte[]{1, 2, 3}));
        when(assets.requireReadyForOwner(eq(10L), eq("000000"), eq(99L))).thenAnswer(i -> source);
        when(store.get(source.getObjectKey())).thenReturn(new byte[]{1, 2, 3});
        when(preparer.prepare(any(), any())).thenReturn(new VoiceCloneAudioPreparer.Prepared(new byte[]{4, 5}, "audio/wav", 10_000));
        when(profiles.lockOwner(anyString(), anyLong())).thenAnswer(i -> i.getArgument(1));
        when(profiles.insert(any(KgfVoiceProfile.class))).thenAnswer(i -> {
            KgfVoiceProfile p = i.getArgument(0); p.setId((long) rows.size() + 1); rows.put(p.getId(), p); return 1;
        });
        when(profiles.selectById(any(java.io.Serializable.class))).thenAnswer(i -> rows.get(i.getArgument(0)));
        when(profiles.lockProfile(anyString(), anyLong(), anyLong())).thenAnswer(i -> rows.get(i.getArgument(2)));
        when(profiles.findRequest(anyString(), anyLong(), anyString())).thenAnswer(i -> rows.values().stream()
            .filter(p -> p.getRequestId().equals(i.getArgument(2))).findFirst().orElse(null));
        when(profiles.findSource(anyString(), anyLong(), anyLong(), anyInt())).thenAnswer(i -> rows.values().stream()
            .filter(p -> p.getAssetId().equals(i.getArgument(2)) && p.getAssetVersion().equals(i.getArgument(3))).findFirst().orElse(null));
        when(profiles.updateById(any(KgfVoiceProfile.class))).thenReturn(1);
        when(profiles.listOwned(anyString(), anyLong())).thenAnswer(i -> List.copyOf(rows.values()));
        when(jobs.insert(any(KgfMediaJob.class))).thenAnswer(i -> {
            KgfMediaJob job = i.getArgument(0); job.setId(50L);
            when(jobs.selectById(any(java.io.Serializable.class))).thenReturn(job); return 1;
        });
        when(jobs.updateById(any(KgfMediaJob.class))).thenReturn(1);
        when(jobs.update(isNull(), any())).thenReturn(1);
        doAnswer(i -> { i.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class)); return null; })
            .when(tx).executeWithoutResult(any());
        doAnswer(i -> { pending.add(i.getArgument(0)); return null; }).when(runner).submit(any());
        when(client.uploadCloneAudio(any(), eq("audio/wav"))).thenReturn(42L);
        when(client.cloneVoice(eq(42L), anyString())).thenAnswer(i -> new VoiceCloneClient.CloneReceipt(i.getArgument(1)));
        service = new KgfVoiceProfileService(profiles, assets, store, client, preparer, availability,
            properties, jobs, audits, refs, courses, runner, tx);
    }

    @AfterEach void close() { login.close(); }

    @Test void createsOneDurableTaskAndReusesRequestAndSourceVersion() {
        VoiceProfileBo request = request();
        var first = service.create(request);
        assertEquals("queued", first.status());
        assertEquals(first.id(), service.create(request).id());
        assertEquals(first.id(), service.create(request()).id());
        assertEquals(1, pending.size());
        verifyNoInteractions(client);
        pending.removeFirst().run();
        assertEquals("ready", service.get(1L).status());
        assertTrue(service.get(1L).canUse());
        verify(client, times(1)).cloneVoice(eq(42L), anyString());
    }

    @Test void unknownNeverBecomesFailedOrTriggersBlindResubmission() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("TIMEOUT", 0, "timeout", null, true));
        service.create(request()); pending.removeFirst().run();
        assertEquals("unknown", service.get(1L).status());
        assertFalse(service.reconcile(1L).canUse());
        assertEquals("unknown", service.get(1L).status());
        service.create(request());
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
    }

    @Test void historicalMinimax2038IsExplainedThroughGetAndListWithoutRewritingTheRow() {
        service.create(request()); pending.removeFirst().run();
        KgfVoiceProfile row = rows.get(1L);
        row.setStatus("failed"); row.setErrorCode("2038"); row.setErrorMessage("供应商拒绝或任务执行失败，已保留素材和记录");
        clearInvocations(profiles, client);
        assertEquals(REAL_NAME_REQUIRED, service.get(1L).errorMessage());
        assertEquals(REAL_NAME_REQUIRED, service.list().getFirst().errorMessage());
        assertEquals("供应商拒绝或任务执行失败，已保留素材和记录", row.getErrorMessage());
        assertFalse(service.get(1L).canUse());
        verify(profiles, never()).updateById(any(KgfVoiceProfile.class));
        verifyNoInteractions(client);
    }

    @Test void currentMinimax2038PersistsSafeActionableMessageAndKeepsOriginalTask() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("2038", 200,
            "untrusted provider account detail", "private-trace", false));
        service.create(request()); pending.removeFirst().run();
        var result = service.get(1L);
        assertEquals("failed", result.status());
        assertEquals(REAL_NAME_REQUIRED, result.errorMessage());
        assertEquals(REAL_NAME_REQUIRED, rows.get(1L).getErrorMessage());
        assertEquals("2038", rows.get(1L).getErrorCode());
        assertEquals(42L, rows.get(1L).getProviderFileId());
        assertTrue(rows.get(1L).getCloneSubmitted());
        assertFalse(result.canUse());
        service.reconcile(1L);
        verify(client, times(1)).uploadCloneAudio(any(), anyString());
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
        verify(client, never()).isListedClonedVoice(anyString());
        assertTrue(pending.isEmpty());
    }

    @Test void anotherProviderOrErrorCodeDoesNotReceiveMinimaxRealNameInstructions() {
        service.create(request()); pending.removeFirst().run();
        KgfVoiceProfile row = rows.get(1L); row.setStatus("failed"); row.setErrorMessage("已脱敏的其他错误");
        row.setProvider("other-provider"); row.setErrorCode("2038");
        assertEquals("已脱敏的其他错误", service.get(1L).errorMessage());
        row.setProvider("minimax"); row.setErrorCode("1004");
        assertEquals("已脱敏的其他错误", service.list().getFirst().errorMessage());
    }

    @Test void ambiguous2038KeepsUnknownSemanticsInsteadOfClaimingAnAccountFailure() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("2038", 503,
            "untrusted provider detail", null, true));
        service.create(request()); pending.removeFirst().run();
        assertEquals("unknown", service.get(1L).status());
        assertTrue(service.get(1L).errorMessage().contains("是否受理尚不确定"));
        assertFalse(service.get(1L).errorMessage().contains("实名认证"));
        assertFalse(service.get(1L).canUse());
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
    }

    @Test void historical2061HasSafeExplanationWithoutRewritingOrEnablingRetry() {
        service.create(request()); pending.removeFirst().run();
        KgfVoiceProfile row = rows.get(1L);
        row.setStatus("failed"); row.setErrorCode("2061"); row.setErrorMessage("供应商拒绝或任务执行失败，已保留素材和记录");
        clearInvocations(profiles, client);
        assertEquals(PLAN_NOT_SUPPORTED, service.get(1L).errorMessage());
        assertEquals(PLAN_NOT_SUPPORTED, service.list().getFirst().errorMessage());
        assertFalse(service.get(1L).canRetry());
        assertThrows(ServiceException.class, () -> service.retry(1L));
        assertEquals("供应商拒绝或任务执行失败，已保留素材和记录", row.getErrorMessage());
        verify(profiles, never()).updateById(any(KgfVoiceProfile.class));
        verifyNoInteractions(client);
    }

    @Test void current2061PersistsSafePlanExplanationAndRetainsOriginalResources() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("2061", 200,
            "untrusted status_msg containing account detail", "private-trace", false));
        service.create(request()); pending.removeFirst().run();
        assertEquals("failed", service.get(1L).status());
        assertEquals(PLAN_NOT_SUPPORTED, service.get(1L).errorMessage());
        assertEquals(PLAN_NOT_SUPPORTED, rows.get(1L).getErrorMessage());
        assertEquals("2061", rows.get(1L).getErrorCode());
        assertEquals(42L, rows.get(1L).getProviderFileId());
        assertFalse(service.get(1L).canRetry());
        assertFalse(service.get(1L).canUse());
        service.reconcile(1L);
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
        verify(client, never()).isListedClonedVoice(anyString());
        assertTrue(pending.isEmpty());
    }

    @Test void planExplanationDoesNotMisclassifyOtherProvidersOrUnknownOutcomes() {
        service.create(request()); pending.removeFirst().run();
        KgfVoiceProfile row = rows.get(1L); row.setStatus("failed"); row.setErrorCode("2061");
        row.setProvider("other-provider"); row.setErrorMessage("已脱敏的其他错误");
        assertEquals("已脱敏的其他错误", service.get(1L).errorMessage());
        row.setProvider("minimax"); row.setStatus("unknown"); row.setErrorMessage("云端是否受理尚不确定");
        assertEquals("云端是否受理尚不确定", service.get(1L).errorMessage());
        assertFalse(service.get(1L).canRetry());
    }

    @Test void sourceRevocationDuringCloudCallCannotProduceUsableProfile() {
        when(client.cloneVoice(anyLong(), anyString())).thenAnswer(i -> {
            when(assets.requireReadyForOwner(anyLong(), anyString(), anyLong())).thenThrow(new ServiceException("授权已撤回"));
            return new VoiceCloneClient.CloneReceipt(i.getArgument(1));
        });
        service.create(request()); pending.removeFirst().run();
        assertEquals("revoked", service.get(1L).status());
        assertFalse(service.get(1L).canUse());
    }

    @Test void ownershipVersionAndConsentAreRecheckedForEveryUse() {
        service.create(request()); pending.removeFirst().run();
        assertThrows(ServiceException.class, () -> service.requireUsable(1L, "other", 99L));
        assertThrows(ServiceException.class, () -> service.requireUsable(1L, "000000", 100L));
        source.setVersion(2);
        assertThrows(ServiceException.class, () -> service.requireUsable(1L, "000000", 99L));
        assertFalse(service.list().getFirst().canUse());
    }

    @Test void cleanupFailureNeverRestoresRevokedPermission() {
        service.create(request()); pending.removeFirst().run();
        doThrow(new AiApiException("1004", 200, "rejected", null, false)).when(client).deleteClonedVoice(anyString());
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("revoked", service.get(1L).status());
        assertEquals("failed", service.get(1L).cleanupStatus());
        assertFalse(service.get(1L).canUse());
        assertTrue(service.get(1L).errorMessage().contains("显式重试"));
        assertNotNull(rows.get(1L).getProviderFileDeletedAt(), "音色删除失败不能阻止已知原音清理");
        doNothing().when(client).deleteClonedVoice(anyString());
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("completed", service.get(1L).cleanupStatus());
        verify(client, times(2)).deleteClonedVoice(anyString());
        verify(client, times(1)).deleteCloneFile(42L);
    }

    @Test void cleanupDeletesVoiceThenFileAndPersistsBothReceiptsWithoutRepeating() {
        service.create(request()); pending.removeFirst().run();
        verify(client, never()).deleteCloneFile(anyLong());
        service.revoke(1L); pending.removeFirst().run();
        var ordered = inOrder(client);
        ordered.verify(client).deleteClonedVoice(rows.get(1L).getProviderVoiceId());
        ordered.verify(client).deleteCloneFile(42L);
        assertNotNull(rows.get(1L).getProviderVoiceDeletedAt());
        assertNotNull(rows.get(1L).getProviderFileDeletedAt());
        assertEquals("completed", service.get(1L).cleanupStatus());
        assertFalse(service.revoke(1L).canUse());
        assertTrue(pending.isEmpty());
        verify(client, times(1)).deleteClonedVoice(anyString());
        verify(client, times(1)).deleteCloneFile(42L);
    }

    @Test void explicitRetryDeletesOnlyFileAfterConfirmedVoiceDeletion() {
        service.create(request()); pending.removeFirst().run();
        doThrow(new AiApiException("1004", 200, "rejected", null, false)).doNothing().when(client).deleteCloneFile(42L);
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("failed", service.get(1L).cleanupStatus());
        assertNotNull(rows.get(1L).getProviderVoiceDeletedAt());
        assertNull(rows.get(1L).getProviderFileDeletedAt());
        assertEquals(42L, rows.get(1L).getProviderFileId());
        service.reconcile(1L);
        assertTrue(pending.isEmpty(), "核对端点不能暗中删除资源");
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("completed", service.get(1L).cleanupStatus());
        verify(client, times(1)).deleteClonedVoice(anyString());
        verify(client, times(2)).deleteCloneFile(42L);
        verify(client, never()).isListedClonedVoice(anyString());
    }

    @Test void unknownDeletionDoesNotGuessSuccessOrOfferAutomaticRetry() {
        service.create(request()); pending.removeFirst().run();
        doThrow(new AiApiException("TIMEOUT", 0, "timeout", null, true)).when(client).deleteCloneFile(42L);
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("unsupported", service.get(1L).cleanupStatus());
        assertTrue(service.get(1L).errorMessage().contains("人工核对"));
        assertNotNull(rows.get(1L).getProviderVoiceDeletedAt());
        assertNull(rows.get(1L).getProviderFileDeletedAt());
        service.reconcile(1L); service.revoke(1L);
        assertTrue(pending.isEmpty());
        verify(client, times(1)).deleteCloneFile(42L);
        verify(client, never()).isListedClonedVoice(anyString());
    }

    @Test void uploadReceiptArrivingAfterRevocationIsPersistedAndCleanedAfterWorkerExit() {
        when(client.uploadCloneAudio(any(), anyString())).thenAnswer(i -> {
            service.revoke(1L);
            assertTrue(pending.isEmpty());
            verify(client, never()).deleteCloneFile(anyLong());
            return 42L;
        });
        service.create(request()); pending.removeFirst().run();
        assertEquals(42L, rows.get(1L).getProviderFileId());
        assertEquals("revoked", service.get(1L).status());
        assertEquals(1, pending.size());
        pending.removeFirst().run();
        verify(client, never()).cloneVoice(anyLong(), anyString());
        verify(client, never()).deleteClonedVoice(anyString());
        verify(client).deleteCloneFile(42L);
        assertEquals("completed", service.get(1L).cleanupStatus());
    }

    @Test void queuedCancellationNeedsNoCleanupAndDoesNotUpload() {
        service.create(request());
        assertEquals("not_required", service.revoke(1L).cleanupStatus());
        pending.removeFirst().run();
        assertTrue(pending.isEmpty());
        verifyNoInteractions(client);
    }

    @Test void uploadedFileCanBeCleanedWhenCloneNeverSubmitted() {
        service.create(request()); pending.removeFirst().run();
        var row = rows.get(1L); row.setStatus("failed"); row.setCloneSubmitted(false);
        service.revoke(1L); pending.removeFirst().run();
        verify(client, never()).deleteClonedVoice(anyString());
        verify(client).deleteCloneFile(42L);
        assertEquals("completed", service.get(1L).cleanupStatus());
    }

    @Test void interruptedDeletionMarkerRequiresManualReviewAndNeverBecomesCompleted() {
        service.create(request()); pending.removeFirst().run();
        var row = rows.get(1L); row.setStatus("revoked"); row.setCleanupStatus("pending");
        row.setErrorCode("CLEANUP_VOICE_IN_FLIGHT");
        assertEquals("unsupported", service.revoke(1L).cleanupStatus());
        assertTrue(pending.isEmpty());
        verify(client, never()).deleteClonedVoice(anyString());
        verify(client, never()).deleteCloneFile(anyLong());
    }

    @Test void cloneRejectionStillAllowsOriginalFileCleanupWithoutGuessingVoiceNotFound() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("1004", 200, "rejected", null, false));
        service.create(request()); pending.removeFirst().run();
        doThrow(new AiApiException("VOICE_NOT_FOUND", 200, "not found", null, false)).when(client).deleteClonedVoice(anyString());
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("revoked", service.get(1L).status());
        assertEquals("failed", service.get(1L).cleanupStatus());
        assertNull(rows.get(1L).getProviderVoiceDeletedAt());
        assertNotNull(rows.get(1L).getProviderFileDeletedAt());
        verify(client).deleteCloneFile(42L);
        verify(client, never()).isListedClonedVoice(anyString());
    }

    @Test void unknownVoiceDeletionStillCleansKnownFileButRequiresManualReview() {
        service.create(request()); pending.removeFirst().run();
        doThrow(new AiApiException("503", 503, "unavailable", null, true)).when(client).deleteClonedVoice(anyString());
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("unsupported", service.get(1L).cleanupStatus());
        assertTrue(service.get(1L).errorMessage().contains("人工核对"));
        assertNull(rows.get(1L).getProviderVoiceDeletedAt());
        assertNotNull(rows.get(1L).getProviderFileDeletedAt());
        var ordered = inOrder(client);
        ordered.verify(client).deleteClonedVoice(anyString());
        ordered.verify(client).deleteCloneFile(42L);
        service.revoke(1L); service.reconcile(1L);
        assertTrue(pending.isEmpty());
        verify(client, times(1)).deleteClonedVoice(anyString());
        verify(client, times(1)).deleteCloneFile(42L);
        verify(client, never()).isListedClonedVoice(anyString());
    }

    @Test void activeOriginalLeaseBlocksCleanupUntilAnExplicitRequestAfterExpiry() {
        service.create(request()); pending.removeFirst().run();
        rows.get(1L).setLeaseExpiresAt(new Date(System.currentTimeMillis() + 60_000));
        assertEquals("pending", service.revoke(1L).cleanupStatus());
        assertTrue(pending.isEmpty());
        verify(client, never()).deleteClonedVoice(anyString());
        verify(client, never()).deleteCloneFile(anyLong());
        rows.get(1L).setLeaseExpiresAt(new Date(0));
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("completed", service.get(1L).cleanupStatus());
    }

    @Test void repeatedRevokeDuringEachDeletionDoesNotScheduleOrSubmitDuplicates() {
        service.create(request()); pending.removeFirst().run();
        doAnswer(i -> { service.revoke(1L); assertTrue(pending.isEmpty()); return null; }).when(client).deleteClonedVoice(anyString());
        doAnswer(i -> { service.revoke(1L); assertTrue(pending.isEmpty()); return null; }).when(client).deleteCloneFile(anyLong());
        service.revoke(1L); pending.removeFirst().run();
        assertEquals("completed", service.get(1L).cleanupStatus());
        verify(client, times(1)).deleteClonedVoice(anyString());
        verify(client, times(1)).deleteCloneFile(42L);
    }

    @Test void sourceRetirementStillSchedulesCleanupWhenCourseInvalidationFails() {
        service.create(request()); pending.removeFirst().run();
        when(profiles.listSource("000000", 99L, 10L)).thenReturn(List.of(rows.get(1L)));
        when(refs.selectList(any())).thenThrow(new ServiceException("课程解绑暂不可用"));
        service.sourceRetired(new KgfMediaAssetService.SourceRetired(10L, "000000", 99L));
        assertEquals("revoked", service.get(1L).status());
        assertEquals(1, pending.size());
        pending.removeFirst().run();
        assertEquals("completed", service.get(1L).cleanupStatus());
        verify(client).deleteClonedVoice(anyString());
        verify(client).deleteCloneFile(42L);
    }

    @Test void disabledMissingSchemaConsentAndQuotaFailBeforeCloudCalls() {
        when(availability.hasSchema()).thenReturn(false);
        assertTrue(service.list().isEmpty());
        when(availability.hasSchema()).thenReturn(true);
        VoiceProfileBo request = request(); request.setExternalConsentAccepted(false);
        assertThrows(ServiceException.class, () -> service.create(request));
        when(profiles.countToday(anyString(), anyLong(), any())).thenReturn(3L);
        assertThrows(ServiceException.class, () -> service.create(request()));
        assertTrue(rows.isEmpty());
        verifyNoInteractions(client);
    }

    @Test void consentCannotBeAppliedToANewerSourceVersionOrChangedRequest() {
        VoiceProfileBo request = request(); request.setAssetVersion(2);
        assertThrows(ServiceException.class, () -> service.create(request));
        request.setAssetVersion(1); service.create(request);
        request.setAssetVersion(2);
        assertThrows(ServiceException.class, () -> service.create(request));
        verifyNoInteractions(client);
    }

    @Test void uploadUnknownRevocationNeverClaimsNoCleanupIsRequired() {
        when(client.uploadCloneAudio(any(), anyString())).thenThrow(new AiApiException("TIMEOUT", 0, "timeout", null, true));
        service.create(request()); pending.removeFirst().run();
        assertEquals("unknown", service.get(1L).status());
        assertEquals("unsupported", service.revoke(1L).cleanupStatus());
        verify(client, never()).cloneVoice(anyLong(), anyString());
        verify(client, never()).deleteClonedVoice(anyString());
    }

    @Test void revocationDuringCloneWaitsForItsReceiptBeforeCloudDeletion() {
        when(client.cloneVoice(anyLong(), anyString())).thenAnswer(i -> {
            service.revoke(1L);
            assertTrue(pending.isEmpty(), "复刻仍在执行时不能抢先删除尚未创建完成的远端音色");
            return new VoiceCloneClient.CloneReceipt(i.getArgument(1));
        });
        service.create(request()); pending.removeFirst().run();
        assertEquals("revoked", service.get(1L).status());
        assertEquals(1, pending.size());
        pending.removeFirst().run();
        verify(client).deleteClonedVoice(anyString());
        assertEquals("completed", service.get(1L).cleanupStatus());
    }

    @Test void onlyPositiveListingCanRecoverAnUnknownOriginalClone() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("TIMEOUT", 0, "timeout", null, true));
        service.create(request()); pending.removeFirst().run();
        when(client.isListedClonedVoice(anyString())).thenReturn(true);
        assertTrue(service.reconcile(1L).canUse());
        verify(client, times(1)).uploadCloneAudio(any(), anyString());
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
    }

    @Test void missingCredentialsAreKnownFailureButLocalPostCallFailureIsUnknown() {
        assertFalse(KgfVoiceProfileService.ambiguous(new AiApiException("NO_API_KEY", 0, "missing", null, false)));
        assertFalse(KgfVoiceProfileService.ambiguous(new AiApiException("BAD_API_KEY", 0, "invalid", null, false)));
        assertTrue(KgfVoiceProfileService.ambiguous(new ServiceException("回执保存失败")));
        assertFalse(KgfVoiceProfileService.ambiguous(new AiApiException("1002", 200, "quota", null, true)));
    }

    @Test void expiredConsentBlocksCurrentCatalogAndEveryResolution() {
        service.create(request()); pending.removeFirst().run();
        when(assets.requireReadyForOwner(anyLong(), anyString(), anyLong())).thenThrow(new ServiceException("授权已过期"));
        assertFalse(service.list().getFirst().canUse());
        assertThrows(ServiceException.class, () -> service.requireUsable(1L, "000000", 99L));
        assertThrows(ServiceException.class, () -> service.requireUsableLocked(1L, "000000", 99L));
    }

    @Test void boundedWorkerAdmissionDoesNotCreateAnotherCloudTaskWhileBusy() {
        service.create(request());
        KgfMediaAsset second = new KgfMediaAsset(); second.setId(11L); second.setVersion(1); second.setConsentId(8L);
        second.setKind("voice"); second.setContentType("audio/wav");
        when(assets.requireReadyForOwner(11L, "000000", 99L)).thenReturn(second);
        VoiceProfileBo other = request(); other.setAssetId(11L);
        assertThrows(ServiceException.class, () -> service.create(other));
        assertEquals(1, rows.size());
        assertEquals(1, pending.size());
        verifyNoInteractions(client);
    }

    @Test void retry2038UsesOriginalFileAndVoiceOnceWithoutUploadOrNewProfile() {
        failed2038();
        String voiceId = rows.get(1L).getProviderVoiceId();
        doReturn(new VoiceCloneClient.CloneReceipt(voiceId)).when(client).cloneVoice(42L, voiceId);
        assertTrue(service.get(1L).canRetry());
        assertEquals("cloning", service.retry(1L).status());
        assertFalse(service.get(1L).canRetry());
        assertEquals("cloning", service.retry(1L).status());
        assertEquals(1, pending.size());
        pending.removeFirst().run();
        assertEquals("ready", service.retry(1L).status());
        assertEquals(1, rows.size());
        verify(client).cloneVoice(42L, voiceId);
        verify(client, never()).uploadCloneAudio(any(), anyString());
        verify(profiles, never()).insert(any(KgfVoiceProfile.class));
        verify(jobs, never()).insert(any(KgfMediaJob.class));
        verify(jobs).update(isNull(), any());
        assertTrue(pending.isEmpty());
    }

    @Test void retryEligibilityRejectsOtherFailureMissingOrDeletedResourcesAndConsentChanges() {
        failed2038();
        KgfVoiceProfile row = rows.get(1L);
        row.setErrorCode("1004"); assertRetryBlocked(); row.setErrorCode("2038");
        row.setProvider("other"); assertRetryBlocked(); row.setProvider("minimax");
        row.setProviderFileId(null); assertRetryBlocked(); row.setProviderFileId(42L);
        row.setProviderFileDeletedAt(new Date()); assertRetryBlocked(); row.setProviderFileDeletedAt(null);
        row.setProviderVoiceDeletedAt(new Date()); assertRetryBlocked(); row.setProviderVoiceDeletedAt(null);
        row.setCleanupStatus("pending"); assertRetryBlocked(); row.setCleanupStatus("not_required");
        row.setCloneSubmitted(false); assertRetryBlocked(); row.setCloneSubmitted(true);
        row.setExternalConsentedAt(null); assertRetryBlocked(); row.setExternalConsentedAt(new Date());
        String evidence = row.getConsentEvidenceHash(); row.setConsentEvidenceHash("changed"); assertRetryBlocked(); row.setConsentEvidenceHash(evidence);
        source.setVersion(2); assertRetryBlocked(); source.setVersion(1);
        source.setConsentId(8L); assertRetryBlocked(); source.setConsentId(7L);
        row.setLeaseExpiresAt(new Date(System.currentTimeMillis() + 60_000)); assertRetryBlocked();
        assertTrue(pending.isEmpty()); verifyNoInteractions(client);
    }

    @Test void retryCannotCrossOwnerOrTenantAndRechecksSourceBeforeTheAsyncCall() {
        failed2038();
        login.when(LoginHelper::getUserId).thenReturn(100L);
        assertThrows(ServiceException.class, () -> service.retry(1L));
        login.when(LoginHelper::getUserId).thenReturn(99L);
        rows.get(1L).setTenantId("other");
        assertThrows(ServiceException.class, () -> service.retry(1L));
        rows.get(1L).setTenantId("000000");
        service.retry(1L);
        when(assets.requireReadyForOwner(anyLong(), anyString(), anyLong())).thenThrow(new ServiceException("源授权已撤回"));
        pending.removeFirst().run();
        assertFalse(service.get(1L).canUse()); assertFalse(service.get(1L).canRetry());
        assertFalse(rows.get(1L).getLeaseExpiresAt().after(new Date()));
        verifyNoInteractions(client);
    }

    @Test void retryQueueRejectionReleasesReservationWithoutCallingCloudOrLosing2038() {
        failed2038();
        doThrow(new java.util.concurrent.RejectedExecutionException("queue full")).when(runner).submit(any());
        assertThrows(ServiceException.class, () -> service.retry(1L));
        assertEquals("2038", rows.get(1L).getErrorCode());
        assertTrue(service.get(1L).canRetry());
        verifyNoInteractions(client);
        doAnswer(i -> { pending.add(i.getArgument(0)); return null; }).when(runner).submit(any());
        service.retry(1L);
        assertEquals(1, pending.size());
    }

    @Test void retryTimeoutStaysUnknownAndCannotBeSubmittedAgain() {
        failed2038();
        doThrow(new AiApiException("TIMEOUT", 0, "timeout", null, true)).when(client).cloneVoice(anyLong(), anyString());
        service.retry(1L); pending.removeFirst().run();
        assertEquals("unknown", service.get(1L).status());
        assertFalse(service.get(1L).canRetry());
        assertThrows(ServiceException.class, () -> service.retry(1L));
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
        verify(client, never()).uploadCloneAudio(any(), anyString());
        assertFalse(rows.get(1L).getLeaseExpiresAt().after(new Date()));
    }

    @Test void retryRepeated2038UsesUniqueAuditKeysAndReleasesSlotsForTheNextExplicitAttempt() {
        failed2038();
        service.retry(1L); pending.removeFirst().run();
        assertTrue(service.get(1L).canRetry());
        service.retry(1L); pending.removeFirst().run();
        assertEquals(REAL_NAME_REQUIRED, service.get(1L).errorMessage());
        var captured = org.mockito.ArgumentCaptor.forClass(KgfMediaAudit.class);
        verify(audits, times(2)).insert(captured.capture());
        assertEquals(2, captured.getAllValues().stream().map(KgfMediaAudit::getIdempotencyKey).distinct().count());
        verify(client, times(2)).cloneVoice(anyLong(), anyString());
        verify(client, never()).uploadCloneAudio(any(), anyString());
    }

    @Test void revokeDuringRetryPreventsReadyAndWaitsBeforeCleaningOriginalResources() {
        failed2038();
        doAnswer(i -> {
            service.revoke(1L); assertTrue(pending.isEmpty());
            return new VoiceCloneClient.CloneReceipt(i.getArgument(1));
        }).when(client).cloneVoice(anyLong(), anyString());
        service.retry(1L); pending.removeFirst().run();
        assertEquals("revoked", service.get(1L).status());
        assertFalse(service.get(1L).canRetry()); assertFalse(service.get(1L).canUse());
        assertEquals(1, pending.size());
        pending.removeFirst().run();
        verify(client).deleteClonedVoice(anyString()); verify(client).deleteCloneFile(42L);
        verify(client, never()).uploadCloneAudio(any(), anyString());
    }

    @Test void disabledFeatureBlocksAdmissionAndTheQueuedRetryBeforeCloudCall() {
        failed2038();
        properties.setEnabled(false); assertRetryBlocked(); properties.setEnabled(true);
        service.retry(1L); properties.setEnabled(false); pending.removeFirst().run();
        verifyNoInteractions(client);
        assertFalse(service.get(1L).canRetry());
        assertFalse(rows.get(1L).getLeaseExpiresAt().after(new Date()));
    }

    @Test void oldInitialWorkerFinallyCannotClearANewAttemptLeaseFromAnotherInstance() {
        Date newerLease = new Date(System.currentTimeMillis() + 120_000);
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("2038", 200, "real name required", null, false));
        when(jobs.updateById(any(KgfMediaJob.class))).thenAnswer(i -> {
            KgfMediaJob update = i.getArgument(0);
            if ("failed".equals(update.getStatus())) {
                jobs.selectById(50L).setRetryCount(1);
                rows.get(1L).setStatus("cloning"); rows.get(1L).setLeaseExpiresAt(newerLease);
            }
            return 1;
        });
        service.create(request()); pending.removeFirst().run();
        assertEquals("cloning", rows.get(1L).getStatus());
        assertEquals(newerLease, rows.get(1L).getLeaseExpiresAt());
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
    }

    @Test void staleQueuedRetryCannotCallCloudOrClearANewerAttemptLease() {
        failed2038(); service.retry(1L);
        Date newerLease = new Date(System.currentTimeMillis() + 120_000);
        jobs.selectById(50L).setRetryCount(2);
        rows.get(1L).setLeaseExpiresAt(newerLease);
        pending.removeFirst().run();
        assertEquals(newerLease, rows.get(1L).getLeaseExpiresAt());
        assertEquals("cloning", rows.get(1L).getStatus());
        verifyNoInteractions(client);
    }

    @Test void simultaneousRetryClicksShareOnePersistedAttemptAndOneWorker() throws Exception {
        failed2038();
        Object rowLock = new Object();
        doAnswer(i -> {
            synchronized (rowLock) { i.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class)); }
            return null;
        }).when(tx).executeWithoutResult(any());
        var ready = new java.util.concurrent.CountDownLatch(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var threads = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<String> click = () -> {
                try (var threadLogin = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
                    threadLogin.when(LoginHelper::getUserId).thenReturn(99L);
                    ready.countDown(); assertTrue(start.await(5, java.util.concurrent.TimeUnit.SECONDS));
                    return service.retry(1L).status();
                }
            };
            var first = threads.submit(click); var second = threads.submit(click);
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS)); start.countDown();
            assertEquals("cloning", first.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("cloning", second.get(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(1, pending.size());
        assertEquals(1, jobs.selectById(50L).getRetryCount());
        pending.removeFirst().run();
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
        verify(client, never()).uploadCloneAudio(any(), anyString());
    }

    @Test void changedSourceVersionAfterQueueingPreventsTheRetryCloudCall() {
        failed2038(); service.retry(1L); source.setVersion(2);
        pending.removeFirst().run();
        verifyNoInteractions(client);
        assertFalse(service.get(1L).canRetry());
        assertFalse(rows.get(1L).getLeaseExpiresAt().after(new Date()));
    }

    @Test void localBusyHasNoExternalCallAndExplicitRetryUploadsAndClonesExactlyOnce() {
        failedLocalBusy();
        String voiceId = rows.get(1L).getProviderVoiceId();
        assertEquals("LOCAL_MEDIA_BUSY", rows.get(1L).getErrorCode());
        assertTrue(service.get(1L).canRetry());
        assertTrue(service.get(1L).errorMessage().contains("尚未"));
        verifyNoInteractions(client);
        doReturn(new VoiceCloneAudioPreparer.Prepared(new byte[]{4, 5}, "audio/wav", 10_000)).when(preparer).prepare(any(), any());
        assertEquals("queued", service.retry(1L).status());
        assertEquals("queued", service.retry(1L).status());
        assertEquals(1, pending.size());
        pending.removeFirst().run();
        assertEquals("ready", service.get(1L).status());
        assertTrue(service.get(1L).canUse());
        assertEquals(voiceId, rows.get(1L).getProviderVoiceId());
        assertEquals(1, rows.size());
        verify(client, times(1)).uploadCloneAudio(any(), eq("audio/wav"));
        verify(client, times(1)).cloneVoice(42L, voiceId);
        verify(profiles, never()).insert(any(KgfVoiceProfile.class));
    }

    @Test void repeatedLocalBusyRemainsExplicitlyRetryableAndNeverAutomaticallyQueuesOrUploads() {
        failedLocalBusy();
        for (int attempt = 1; attempt <= 2; attempt++) {
            service.retry(1L); pending.removeFirst().run();
            assertEquals("failed", service.get(1L).status());
            assertTrue(service.get(1L).canRetry());
            assertEquals(attempt, jobs.selectById(50L).getRetryCount());
            assertTrue(pending.isEmpty());
            assertFalse(rows.get(1L).getLeaseExpiresAt().after(new Date()));
        }
        verifyNoInteractions(client);
    }

    @Test void localRetryRechecksAuthorizationVersionAndNeverAcceptsExternalReceiptOrSubmittedClone() {
        failedLocalBusy();
        var row = rows.get(1L);
        row.setProviderFileId(42L); assertRetryBlocked(); row.setProviderFileId(null);
        row.setCloneSubmitted(true); assertRetryBlocked(); row.setCloneSubmitted(false);
        row.setCleanupStatus("pending"); assertRetryBlocked(); row.setCleanupStatus("not_required");
        source.setVersion(2); assertRetryBlocked(); source.setVersion(1);
        source.setConsentId(8L); assertRetryBlocked(); source.setConsentId(7L);
        row.setLeaseExpiresAt(new Date(System.currentTimeMillis() + 60000)); assertRetryBlocked(); row.setLeaseExpiresAt(new Date(0));
        when(assets.requireReadyForOwner(anyLong(), anyString(), anyLong())).thenThrow(new ServiceException("授权已过期"));
        assertRetryBlocked();
        verifyNoInteractions(client);
    }

    @Test void revokedLocalRetryCannotUploadWhenTheWorkerEventuallyRuns() {
        failedLocalBusy();
        service.retry(1L);
        service.revoke(1L);
        pending.removeFirst().run();
        assertEquals("revoked", service.get(1L).status());
        assertFalse(service.get(1L).canRetry());
        verifyNoInteractions(client);
    }

    @Test void staleLocalRetryCannotUploadOrClearNewAttemptLease() {
        failedLocalBusy(); service.retry(1L);
        Date newerLease = new Date(System.currentTimeMillis() + 120000);
        jobs.selectById(50L).setRetryCount(2);
        rows.get(1L).setLeaseExpiresAt(newerLease);
        pending.removeFirst().run();
        assertEquals(newerLease, rows.get(1L).getLeaseExpiresAt());
        verifyNoInteractions(client);
    }

    @Test void localRetryQueueRejectionRetainsLocalBusyAndDoesNotClaimAnUploadedFile() {
        failedLocalBusy();
        doThrow(new java.util.concurrent.RejectedExecutionException("queue full")).when(runner).submit(any());
        assertThrows(ServiceException.class, () -> service.retry(1L));
        assertEquals("LOCAL_MEDIA_BUSY", rows.get(1L).getErrorCode());
        assertTrue(service.get(1L).canRetry());
        assertNull(rows.get(1L).getProviderFileId());
        verifyNoInteractions(client);
    }

    @Test void upload503CannotMasqueradeAsLocalBusyBecauseExternalSubmissionWasAlreadyAttempted() {
        when(client.uploadCloneAudio(any(), anyString())).thenThrow(new ServiceException("remote unavailable", 503));
        service.create(request()); pending.removeFirst().run();
        assertEquals("unknown", service.get(1L).status());
        assertNotEquals("LOCAL_MEDIA_BUSY", rows.get(1L).getErrorCode());
        assertFalse(service.get(1L).canRetry());
        assertThrows(ServiceException.class, () -> service.retry(1L));
        verify(client, times(1)).uploadCloneAudio(any(), anyString());
        verify(client, never()).cloneVoice(anyLong(), anyString());
    }

    @Test void initialLocalQueueRejectionHasNoCloudReceiptAndCanContinueTheSameCreatedProfile() {
        doThrow(new ServiceException("本地队列繁忙", 503)).when(runner).submit(any());
        var failed = service.create(request());
        assertEquals("failed", failed.status());
        assertEquals("LOCAL_MEDIA_BUSY", rows.get(1L).getErrorCode());
        assertTrue(failed.canRetry());
        verifyNoInteractions(client);
        doAnswer(i -> { pending.add(i.getArgument(0)); return null; }).when(runner).submit(any());
        service.retry(1L); pending.removeFirst().run();
        assertEquals("ready", service.get(1L).status());
        assertEquals(1, rows.size());
        verify(client, times(1)).uploadCloneAudio(any(), anyString());
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
    }

    @Test void cloud503CannotMasqueradeAsLocalBusyAfterCloningSubmission() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("503", 503, "remote unavailable", null, true));
        service.create(request()); pending.removeFirst().run();
        assertEquals("unknown", service.get(1L).status());
        assertFalse(service.get(1L).canRetry());
        assertNotEquals("LOCAL_MEDIA_BUSY", rows.get(1L).getErrorCode());
        assertThrows(ServiceException.class, () -> service.retry(1L));
        verify(client, times(1)).cloneVoice(anyLong(), anyString());
    }

    @Test void untrustedProviderErrorCannotUseTheReservedLocalBusyCode() {
        when(client.uploadCloneAudio(any(), anyString())).thenThrow(new AiApiException("LOCAL_MEDIA_BUSY", 200, "rejected", null, false));
        service.create(request()); pending.removeFirst().run();
        assertNotEquals("LOCAL_MEDIA_BUSY", rows.get(1L).getErrorCode());
        assertFalse(service.get(1L).canRetry());
        assertThrows(ServiceException.class, () -> service.retry(1L));
        verify(client, times(1)).uploadCloneAudio(any(), anyString());
    }

    private void failedLocalBusy() {
        when(preparer.prepare(any(), any())).thenThrow(new ServiceException("本地媒体繁忙", 503));
        service.create(request()); pending.removeFirst().run();
        clearInvocations(client, profiles, jobs, audits);
    }

    private void failed2038() {
        when(client.cloneVoice(anyLong(), anyString())).thenThrow(new AiApiException("2038", 200, "real name required", null, false));
        service.create(request()); pending.removeFirst().run();
        clearInvocations(client, profiles, jobs, audits);
    }

    private void assertRetryBlocked() {
        assertFalse(service.get(1L).canRetry());
        assertThrows(ServiceException.class, () -> service.retry(1L));
    }

    private static VoiceProfileBo request() {
        VoiceProfileBo request = new VoiceProfileBo();
        request.setAssetId(10L); request.setAssetVersion(1); request.setLabel("本人讲师声音"); request.setExternalConsentAccepted(true);
        request.setConsentPolicyVersion(KgfVoiceProfileService.CONSENT_POLICY_VERSION);
        request.setRequestId(UUID.randomUUID().toString());
        return request;
    }
}
