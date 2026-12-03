package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.support.CourseJson;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class BackgroundMusicServiceTest {
    private final KgfCourseMapper courses = mock(KgfCourseMapper.class);
    private final KgfMediaMapper media = mock(KgfMediaMapper.class);
    private final KgfMediaObjectStore store = mock(KgfMediaObjectStore.class);
    private final KgfMediaInspector inspector = mock(KgfMediaInspector.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private MockedStatic<LoginHelper> login;
    private MockedStatic<TenantHelper> tenancy;
    private KgfBackgroundMusicService service;
    private KgfCourse course;
    private final AtomicBoolean inTransaction = new AtomicBoolean();

    @BeforeAll
    static void tables() { MpTestSupport.initTables(KgfCourse.class, KgfMedia.class); }

    @BeforeEach
    void setup() {
        login = mockStatic(LoginHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        tenancy = mockStatic(TenantHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        login.when(LoginHelper::getUserId).thenReturn(99L);
        tenancy.when(TenantHelper::isEnable).thenReturn(true);
        tenancy.when(TenantHelper::getTenantId).thenReturn("tenant-a");
        course = new KgfCourse();
        course.setId(100L); course.setCreateBy(99L); course.setTenantId("tenant-a");
        course.setStatus(KgfCourse.REVIEW);
        course.setExtJson("{\"voiceProfileId\":\"kept\"}");
        when(courses.selectById(any(Serializable.class))).thenReturn(course);
        when(courses.selectOne(any())).thenReturn(course);
        when(courses.update(any(), any())).thenReturn(1);
        when(media.insert(any(KgfMedia.class))).thenAnswer(inv -> { inv.<KgfMedia>getArgument(0).setId(20L); return 1; });
        when(inspector.inspect(eq("voice"), anyString(), any())).thenReturn(new KgfMediaInspector.Inspection(3L));
        doAnswer(inv -> {
            inTransaction.set(true);
            try { inv.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class)); }
            finally { inTransaction.set(false); }
            return null;
        }).when(tx).executeWithoutResult(any());
        service = new KgfBackgroundMusicService(courses, media, store, inspector, tx);
    }

    @AfterEach
    void close() { login.close(); tenancy.close(); }

    @Test
    void uploadStoresInspectedDurationAndSelfDeclarationWithoutExposingStorageKey() {
        var result = service.upload(100L, file(), true, "本课程公开播放", 0.2);
        assertEquals(20L, result.mediaId());
        assertEquals(3L, result.durationSeconds());
        assertEquals(0.2, result.volume());
        assertTrue(result.rightsStatement().contains("自声明"));
        assertFalse(result.toString().contains("kgf/background-music/"));
        var row = org.mockito.ArgumentCaptor.forClass(KgfMedia.class);
        verify(media).insert(row.capture());
        var snapshot = CourseJson.readOrNull(row.getValue().getMetaJson());
        assertTrue(snapshot.path("rightsConfirmed").asBoolean());
        assertEquals("本课程公开播放", snapshot.path("scope").asText());
        assertEquals(64, snapshot.path("sha256").asText().length());
        assertEquals(99L, snapshot.path("confirmedBy").asLong());
    }

    @Test
    void rightsScopeIdentityStateAndSizeAreValidatedBeforeAnyObjectWrite() {
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), false, "本课程", 0.2));
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), true, "", 0.2));
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), true, "本课程", Double.NaN));
        course.setStatus(KgfCourse.PUBLISHED);
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), true, "本课程", 0.2));
        course.setStatus(KgfCourse.REVIEW);
        course.setCreateBy(98L);
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), true, "本课程", 0.2));
        course.setCreateBy(99L);
        course.setTenantId("tenant-b");
        assertThrows(ServiceException.class, () -> service.get(100L));
        course.setTenantId("tenant-a");
        login.when(LoginHelper::getUserId).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.remove(100L));
        verifyNoInteractions(store);
    }

    @Test
    void rejectingMediaOrDatabaseFailurePreservesOldMusicAndCleansOnlyNewObject() {
        KgfMedia old = oldMusic();
        when(media.selectList(any())).thenReturn(List.of(old));
        doThrow(new ServiceException("损坏媒体")).when(inspector).inspect(any(), any(), any());
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), true, "本课程", 0.2));
        verifyNoInteractions(store);
        doReturn(new KgfMediaInspector.Inspection(3L)).when(inspector).inspect(any(), any(), any());
        when(courses.update(any(), any())).thenThrow(new IllegalStateException("database unavailable"));
        assertThrows(IllegalStateException.class, () -> service.upload(100L, file(), true, "本课程", 0.2));
        verify(store).delete(argThat(key -> key.startsWith("kgf/background-music/") && !key.equals(old.getObjectKey())));
        verify(store, never()).delete(old.getObjectKey());
    }

    @Test
    void replacingOrRemovingMusicDeletesOldObjectOnlyAfterSuccessfulTransaction() {
        KgfMedia old = oldMusic();
        when(media.selectList(any())).thenReturn(List.of(old));
        doAnswer(inv -> { assertFalse(inTransaction.get()); return null; }).when(store).delete(old.getObjectKey());
        service.upload(100L, file(), true, "本课程", 0.2);
        verify(store).delete(old.getObjectKey());
        course.setStatus(KgfCourse.OFFLINE);
        service.remove(100L);
        verify(store, times(2)).delete(old.getObjectKey());
    }

    @Test
    void changedCourseDuringDecodeCannotReceiveNewMusic() {
        when(inspector.inspect(any(), any(), any())).thenAnswer(inv -> {
            course.setStatus(KgfCourse.PUBLISHED);
            return new KgfMediaInspector.Inspection(3L);
        });
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), true, "本课程", 0.2));
        verify(media, never()).insert(any(KgfMedia.class));
        verify(store).delete(any());
    }

    @Test
    void cleanupFailureDoesNotUndoSuccessfulReplacement() {
        KgfMedia old = oldMusic();
        when(media.selectList(any())).thenReturn(List.of(old));
        doThrow(new IllegalStateException("private-key must not be logged")).when(store).delete(old.getObjectKey());
        assertEquals(20L, service.upload(100L, file(), true, "本课程", 0.2).mediaId());
    }

    @Test
    void rejectsOversizedFileAndInspectedOverlongMusicBeforeStorage() {
        var oversized = mock(org.springframework.web.multipart.MultipartFile.class);
        when(oversized.getSize()).thenReturn(25L * 1024 * 1024 + 1);
        assertThrows(ServiceException.class, () -> service.upload(100L, oversized, true, "本课程", 0.2));
        when(inspector.inspect(any(), any(), any())).thenReturn(new KgfMediaInspector.Inspection(601L));
        assertThrows(ServiceException.class, () -> service.upload(100L, file(), true, "本课程", 0.2));
        verifyNoInteractions(store);
    }

    private KgfMedia oldMusic() {
        KgfMedia row = new KgfMedia(); row.setId(19L); row.setCourseId(100L); row.setTenantId("tenant-a");
        row.setKind("bgm"); row.setObjectKey("kgf/background-music/old"); return row;
    }

    private MockMultipartFile file() {
        return new MockMultipartFile("file", "music.mp3", "audio/mpeg", new byte[]{1, 2, 3});
    }
}
