package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.dromara.kgf.ai.minimax.*;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.biz.domain.*;
import org.dromara.kgf.biz.mapper.*;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 宣传视频状态机只用离线供应商及对象存储；真实合成另由 Composer fixture 验证。 */
@Tag("dev")
class PromotionServiceTest {
    private final KgfCourseMapper courses = mock(KgfCourseMapper.class);
    private final KgfMediaMapper media = mock(KgfMediaMapper.class);
    private final KgfAiRunMapper runs = mock(KgfAiRunMapper.class);
    private final VideoClient video = mock(VideoClient.class);
    private final MiniMaxProperties props = new MiniMaxProperties();
    private final KgfPublicService publicService = mock(KgfPublicService.class);
    private final KgfMediaAssetService assets = mock(KgfMediaAssetService.class);
    private final KgfMediaObjectStore store = mock(KgfMediaObjectStore.class);
    private final KgfPromotionComposer composer = mock(KgfPromotionComposer.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final Map<String, byte[]> objects = new HashMap<>();
    private final Map<Long, KgfMedia> rows = new HashMap<>();
    private final AtomicBoolean inTransaction = new AtomicBoolean();
    private MockedStatic<LoginHelper> login;
    private MockedStatic<TenantHelper> tenant;
    private KgfCourse course;
    private KgfMedia track;
    private KgfPromotionService service;

    @BeforeAll
    static void tables() { MpTestSupport.initTables(KgfCourse.class, KgfMedia.class, KgfAiRun.class); }

    @BeforeEach
    void setup() {
        login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        tenant = mockStatic(TenantHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        login.when(LoginHelper::getUserId).thenReturn(99L);
        tenant.when(TenantHelper::isEnable).thenReturn(true);
        tenant.when(TenantHelper::getTenantId).thenReturn("tenant-a");
        tenant.when(() -> TenantHelper.ignore(org.mockito.ArgumentMatchers.<java.util.function.Supplier<Long>>any()))
            .thenAnswer(inv -> inv.<java.util.function.Supplier<Long>>getArgument(0).get());
        props.setApiKey("offline-test-placeholder");
        course = new KgfCourse(); course.setId(100L); course.setTenantId("tenant-a"); course.setCreateBy(99L);
        course.setStatus(KgfCourse.PUBLISHED); course.setVersion(1); course.setTitle("课程"); course.setSummary("课程简介");
        course.setExtJson("{\"backgroundMusic\":{\"untouched\":true}}");
        when(courses.selectById(any(Serializable.class))).thenReturn(course);
        when(courses.selectOne(any())).thenReturn(course);
        when(courses.update(any(), any())).thenAnswer(inv -> {
            LambdaUpdateWrapper<KgfCourse> update = inv.getArgument(1); update.getSqlSet();
            for (Object value : update.getParamNameValuePairs().values()) {
                if (value instanceof String text && text.startsWith("{")) {
                    var node = CourseJson.readOrNull(text);
                    if (node != null && node.has("attemptId")) {
                        var ext = (ObjectNode) CourseJson.readOrNull(course.getExtJson());
                        ext.set("promotion", node); course.setExtJson(ext.toString());
                    }
                }
            }
            return 1;
        });
        track = new KgfMedia(); track.setId(20L); track.setCourseId(100L); track.setTenantId("tenant-a");
        track.setCreateBy(99L); track.setKind(KgfMedia.AUDIO); track.setLang("zh"); track.setContentType("audio/mpeg");
        track.setObjectKey("kgf/audio/selected.mp3"); track.setDurationMs(30000);
        byte[] audio = {1, 2, 3}; objects.put(track.getObjectKey(), audio);
        track.setMetaJson("{\"sha256\":\"" + LedgerCrypto.sha256Hex(audio) + "\"}");
        rows.put(20L, track);
        when(media.selectList(any())).thenReturn(List.of(track));
        when(media.selectById(any(Serializable.class))).thenAnswer(inv -> rows.get(inv.getArgument(0)));
        when(media.selectOne(any())).thenReturn(track);
        when(media.insert(any(KgfMedia.class))).thenAnswer(inv -> {
            KgfMedia row = inv.getArgument(0); row.setId(30L); rows.put(30L, row); return 1;
        });
        when(runs.selectCount(any())).thenReturn(0L);
        when(runs.insert(any(KgfAiRun.class))).thenAnswer(inv -> { inv.<KgfAiRun>getArgument(0).setId(50L); return 1; });
        when(video.create(any(), any())).thenAnswer(inv -> { assertFalse(inTransaction.get()); return "hailuo-task"; });
        when(video.query("hailuo-task")).thenReturn(new VideoTask("hailuo-task", "succeeded", "file-1", null));
        when(video.download(any())).thenAnswer(inv -> { assertFalse(inTransaction.get()); return new byte[]{4, 5}; });
        when(composer.compose(any(), any(), any(), anyDouble())).thenAnswer(inv -> { assertFalse(inTransaction.get()); return new byte[]{6, 7}; });
        when(store.get(anyString())).thenAnswer(inv -> {
            byte[] bytes = objects.get(inv.getArgument(0)); if (bytes == null) throw new IllegalStateException("missing"); return bytes;
        });
        doAnswer(inv -> { objects.put(inv.getArgument(0), inv.getArgument(1)); return null; }).when(store).put(any(), any(), any());
        doAnswer(inv -> { objects.remove(inv.getArgument(0)); return null; }).when(store).delete(any());
        doAnswer(inv -> { inTransaction.set(true); try { inv.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class)); }
            finally { inTransaction.set(false); } return null; }).when(tx).executeWithoutResult(any());
        service = new KgfPromotionService(courses, media, runs, video, props, publicService, assets, store, composer, tx);
        ReflectionTestUtils.setField(service, "enabled", true);
    }

    @AfterEach
    void close() { login.close(); tenant.close(); }

    @Test
    void defaultDisabledAndMissingConfirmationCannotCallVendor() {
        ReflectionTestUtils.setField(service, "enabled", false);
        assertFalse(service.get(100L).enabled());
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        ReflectionTestUtils.setField(service, "enabled", true);
        assertThrows(ServiceException.class, () -> service.create(100L, false, false));
        verifyNoInteractions(video, runs);
    }

    @Test
    void existingPendingCreationIsIdempotentAndGetNeverPollsSupplier() {
        var first = service.create(100L, true, false);
        var second = service.create(100L, true, false);
        assertEquals(first.attemptId(), second.attemptId());
        assertEquals("hailuo-task", service.get(100L).taskId());
        verify(video, times(1)).create(any(), any());
        verify(video, never()).query(any());
        var reserve = org.mockito.ArgumentCaptor.forClass(KgfAiRun.class);
        verify(runs).insert(reserve.capture());
        assertEquals("promotion.create", reserve.getValue().getScene());
        assertTrue(CourseJson.readOrNull(course.getExtJson()).path("backgroundMusic").path("untouched").asBoolean());
    }

    @Test
    void quotaReservationMustSucceedBeforeSendingAChargeableRequest() {
        when(runs.selectCount(any())).thenReturn(5L);
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        when(runs.selectCount(any())).thenReturn(0L);
        when(runs.insert(any(KgfAiRun.class))).thenReturn(0);
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        verifyNoInteractions(video);
    }

    @Test
    void sharedProviderAccountStopsTheSixthReservationAcrossDifferentTenants() {
        var total = new java.util.concurrent.atomic.AtomicInteger();
        Map<String, Integer> tenantCounts = new HashMap<>();
        when(runs.selectCount(any())).thenAnswer(inv -> {
            var query = (com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<KgfAiRun>) inv.getArgument(0);
            String sql = query.getSqlSegment();
            Object guard = quotaGuard();
            if (guard != null) assertTrue(Thread.holdsLock(guard), "额度统计必须位于全局预留锁内");
            if (!sql.contains("tenant_id")) return (long) total.get();
            return (long) tenantCounts.getOrDefault(TenantHelper.getTenantId(), 0);
        });
        when(runs.insert(any(KgfAiRun.class))).thenAnswer(inv -> {
            Object guard = quotaGuard();
            if (guard != null) assertTrue(Thread.holdsLock(guard), "额度写入必须与统计共用全局锁");
            KgfAiRun row = inv.getArgument(0); row.setId((long) total.incrementAndGet());
            tenantCounts.merge(row.getTenantId(), 1, Integer::sum); return 1;
        });
        when(video.create(any(), any())).thenAnswer(inv -> {
            Object guard = quotaGuard();
            if (guard != null) assertFalse(Thread.holdsLock(guard), "供应商调用不能持有全局预留锁");
            assertFalse(inTransaction.get());
            return "task-" + total.get();
        });
        for (int index = 0; index < 5; index++) {
            String scope = index < 3 ? "tenant-a" : "tenant-b";
            prepareQuotaCourse(100L + index, scope);
            assertEquals("queued", service.create(course.getId(), true, false).status());
        }
        prepareQuotaCourse(105L, "tenant-b");
        assertThrows(ServiceException.class, () -> service.create(105L, true, false));
        assertEquals(3, tenantCounts.get("tenant-a"));
        assertEquals(2, tenantCounts.get("tenant-b"));
        verify(video, times(5)).create(any(), any());
        verify(runs, times(5)).insert(any(KgfAiRun.class));
        var counts = org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(runs, atLeast(6)).selectCount(counts.capture());
        var globalCounts = counts.getAllValues().stream().filter(query -> !query.getSqlSegment().contains("tenant_id")).toList();
        assertEquals(6, globalCounts.size());
        assertNotNull(quotaGuard(), "必须使用单实例全局额度锁");
        for (var query : globalCounts) {
            assertTrue(query.getSqlSegment().contains("create_time >=") && query.getSqlSegment().contains("create_time <"));
            assertTrue(query.getParamNameValuePairs().containsValue("promotion.create"));
        }
        tenant.verify(() -> TenantHelper.ignore(org.mockito.ArgumentMatchers.<java.util.function.Supplier<Long>>any()), times(6));
        verify(runs, never()).selectList(any());
    }

    private Object quotaGuard() {
        return org.springframework.util.ReflectionUtils.findField(KgfPromotionService.class, "quotaLock") == null
            ? null : ReflectionTestUtils.getField(service, "quotaLock");
    }

    private void prepareQuotaCourse(Long id, String tenantId) {
        tenant.when(TenantHelper::getTenantId).thenReturn(tenantId);
        course.setId(id); course.setTenantId(tenantId); course.setExtJson("{}");
        track.setCourseId(id); track.setTenantId(tenantId);
    }

    @Test
    void ambiguousSubmissionNeverAutomaticallyCreatesAnotherPaidTask() {
        when(video.create(any(), any())).thenThrow(new AiApiException("TIMEOUT", 0, "hidden upstream details", null, true));
        assertEquals("unknown", service.create(100L, true, false).status());
        assertEquals("unknown", service.create(100L, true, true).status());
        verify(video, times(1)).create(any(), any());
        assertFalse(service.get(100L).errorMessage().contains("hidden upstream"));
    }

    @Test
    void interruptedSubmittingRecordIsReportedUnknownAfterRestartWithoutResending() {
        course.setExtJson("{\"promotion\":{\"attemptId\":\"previous-process\",\"status\":\"submitting\"}}");
        assertEquals("unknown", service.get(100L).status());
        assertEquals("unknown", service.create(100L, true, true).status());
        verifyNoInteractions(video, runs);
    }

    @Test
    void successfulRefreshDownloadsAndComposesOnceAndKeepsOutputPrivate() {
        service.create(100L, true, false);
        var completed = service.refresh(100L);
        assertEquals("complete", completed.status());
        assertEquals(30L, completed.mediaId());
        assertTrue(completed.contentUrl().endsWith("/promotion/content"));
        assertFalse(completed.toString().contains("kgf/promotion/"));
        assertArrayEquals(new byte[]{6, 7}, service.content(100L).bytes());
        service.refresh(100L);
        verify(video, times(1)).download(any());
        verify(composer, times(1)).compose(any(), any(), any(), anyDouble());
    }

    @Test
    void transientQueryFailureKeepsOriginalTaskAndRefreshCanResume() {
        service.create(100L, true, false);
        when(video.query(any())).thenThrow(new IllegalStateException("temporary"))
            .thenReturn(new VideoTask("hailuo-task", "succeeded", "file-1", null));
        assertEquals("hailuo-task", service.refresh(100L).taskId());
        assertEquals("complete", service.refresh(100L).status());
        verify(video, times(1)).create(any(), any());
    }

    @Test
    void failedTaskRequiresExplicitNewAttemptAndUnknownMustStayBlocked() {
        service.create(100L, true, false);
        when(video.query(any())).thenReturn(new VideoTask("hailuo-task", "failed", null, "private upstream error"));
        assertEquals("failed", service.refresh(100L).status());
        assertEquals("failed", service.create(100L, true, false).status());
        service.create(100L, true, true);
        verify(video, times(2)).create(any(), any());
    }

    @Test
    void ownerTenantPublicationAuthorizationAndAudioMustAllPassBeforeSubmission() {
        course.setCreateBy(98L);
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        course.setCreateBy(99L); course.setTenantId("tenant-b");
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        course.setTenantId("tenant-a"); course.setStatus(KgfCourse.OFFLINE);
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        course.setStatus(KgfCourse.PUBLISHED);
        when(media.selectList(any())).thenReturn(List.of());
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        verifyNoInteractions(video, runs);
    }

    @Test
    void publicationAndTrackSnapshotAreRecheckedBeforeFinalCommit() {
        service.create(100L, true, false);
        when(composer.compose(any(), any(), any(), anyDouble())).thenAnswer(inv -> {
            course.setStatus(KgfCourse.OFFLINE); return new byte[]{6, 7};
        });
        assertNotEquals("complete", service.refresh(100L).status());
        verify(media, never()).insert(any(KgfMedia.class));
        assertThrows(ServiceException.class, () -> service.content(100L));
    }

    @Test
    void completedClipCanBeExplicitlyRegeneratedAndOldObjectSurvivesUntilNewCommit() {
        var ids = new java.util.concurrent.atomic.AtomicLong(29L);
        when(media.insert(any(KgfMedia.class))).thenAnswer(inv -> {
            KgfMedia row = inv.getArgument(0); row.setId(ids.incrementAndGet()); rows.put(row.getId(), row); return 1;
        });
        service.create(100L, true, false);
        var first = service.refresh(100L);
        String oldKey = rows.get(first.mediaId()).getObjectKey();
        clearInvocations(store);
        var next = service.create(100L, true, true);
        assertNotEquals(first.attemptId(), next.attemptId());
        verify(store, never()).delete(oldKey);
        assertEquals("complete", service.refresh(100L).status());
        verify(store).delete(oldKey);
        verify(video, times(2)).create(any(), any());
    }

    @Test
    void staleAudioBecomesTerminalAndRequiresExplicitNewGeneration() {
        service.create(100L, true, false);
        track.setObjectKey("changed-audio.mp3");
        assertEquals("stale", service.refresh(100L).status());
        assertEquals("stale", service.create(100L, true, false).status());
        objects.put(track.getObjectKey(), new byte[]{1, 2, 3});
        assertEquals("queued", service.create(100L, true, true).status());
        verify(video, times(2)).create(any(), any());
    }

    @Test
    void knownTaskIdRemainsRefreshableWhenItsFirstStateCommitFails() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(inv -> {
            inv.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class));
            if (calls.incrementAndGet() == 2) throw new IllegalStateException("first state commit failed");
            return null;
        }).when(tx).executeWithoutResult(any());
        var created = service.create(100L, true, false);
        assertEquals("queued", created.status());
        assertEquals("hailuo-task", created.taskId());
        assertEquals("complete", service.refresh(100L).status());
        verify(video, times(1)).create(any(), any());
    }

    @Test
    void changedAudioOrRevokedAssetGateCannotProduceACompletedClip() {
        when(publicService.course(anyLong(), anyString())).thenThrow(new ServiceException("课程素材授权失效"));
        assertThrows(ServiceException.class, () -> service.create(100L, true, false));
        verifyNoInteractions(video);
        doReturn(null).when(publicService).course(anyLong(), anyString());
        service.create(100L, true, false);
        when(composer.compose(any(), any(), any(), anyDouble())).thenAnswer(inv -> {
            track.setObjectKey("different-audio"); return new byte[]{6, 7};
        });
        assertNotEquals("complete", service.refresh(100L).status());
        verify(media, never()).insert(any(KgfMedia.class));
    }

    @Test
    void compositionFailureResumesFromCachedVideoWithoutAnotherDownload() {
        service.create(100L, true, false);
        when(composer.compose(any(), any(), any(), anyDouble())).thenThrow(new ServiceException("本地合成暂时不可用"))
            .thenReturn(new byte[]{6, 7});
        assertNotEquals("complete", service.refresh(100L).status());
        assertEquals("complete", service.refresh(100L).status());
        verify(video, times(1)).download(any());
        verify(video, times(1)).create(any(), any());
    }

    @Test
    void failedCacheCleanupPointersSurviveNewAttemptsAndCompletionUntilDeletionSucceeds() {
        service.create(100L, true, false);
        when(composer.compose(any(), any(), any(), anyDouble())).thenThrow(new ServiceException("合成暂时失败"));
        service.refresh(100L);
        ObjectNode old = (ObjectNode) CourseJson.readOrNull(course.getExtJson()).path("promotion");
        String source = old.path("sourceKey").asText();
        String older = "kgf/promotion/tenant-a/100/older/source.mp4";
        old.putArray("cleanupSourceKeys").add(older);
        var ext = (ObjectNode) CourseJson.readOrNull(course.getExtJson());
        ext.set("promotion", old); course.setExtJson(ext.toString());
        track.setObjectKey("changed-audio.mp3");
        objects.put(track.getObjectKey(), new byte[]{1, 2, 3});
        assertEquals("stale", service.refresh(100L).status());
        doThrow(new IllegalStateException("storage unavailable")).when(store).delete(source);
        doThrow(new IllegalStateException("storage unavailable")).when(store).delete(older);

        service.create(100L, true, true);
        assertTrue(pendingCleanup().contains(source));
        assertTrue(pendingCleanup().contains(older));
        clearInvocations(store);
        service.get(100L);
        verify(store, never()).delete(any());

        doReturn(new byte[]{6, 7}).when(composer).compose(any(), any(), any(), anyDouble());
        assertEquals("complete", service.refresh(100L).status());
        assertTrue(pendingCleanup().containsAll(List.of(source, older)));
        doNothing().when(store).delete(source);
        doNothing().when(store).delete(older);
        assertEquals("complete", service.refresh(100L).status());
        assertTrue(pendingCleanup().isEmpty());
        verify(video, times(2)).download(any());
    }

    private List<String> pendingCleanup() {
        var keys = CourseJson.readOrNull(course.getExtJson()).path("promotion").path("cleanupSourceKeys");
        List<String> result = new java.util.ArrayList<>();
        keys.forEach(key -> result.add(key.asText()));
        return result;
    }

    @Test
    void commitFailureCannotPersistAnInMemoryCompleteState() {
        service.create(100L, true, false);
        doAnswer(inv -> {
            inTransaction.set(true);
            try {
                inv.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class));
                if (CourseJson.readOrNull(course.getExtJson()).path("promotion").path("status").asText().equals("complete")) {
                    throw new IllegalStateException("commit failed");
                }
            } finally { inTransaction.set(false); }
            return null;
        }).when(tx).executeWithoutResult(any());
        assertNotEquals("complete", service.refresh(100L).status());
        assertNotEquals("complete", service.get(100L).status());
    }

    @Test
    void simultaneousCreatesForOneTenantShareOnePaidSubmission() throws Exception {
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<String> call = () -> {
                try (var threadLogin = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
                     var threadTenant = mockStatic(TenantHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
                    threadLogin.when(LoginHelper::getUserId).thenReturn(99L);
                    threadTenant.when(TenantHelper::isEnable).thenReturn(true);
                    threadTenant.when(TenantHelper::getTenantId).thenReturn("tenant-a");
                    threadTenant.when(() -> TenantHelper.ignore(org.mockito.ArgumentMatchers.<java.util.function.Supplier<Long>>any()))
                        .thenAnswer(inv -> inv.<java.util.function.Supplier<Long>>getArgument(0).get());
                    start.await();
                    return service.create(100L, true, false).attemptId();
                }
            };
            var first = pool.submit(call);
            var second = pool.submit(call);
            start.countDown();
            assertEquals(first.get(5, java.util.concurrent.TimeUnit.SECONDS), second.get(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        verify(video, times(1)).create(any(), any());
        verify(runs, times(1)).insert(any(KgfAiRun.class));
    }
}
