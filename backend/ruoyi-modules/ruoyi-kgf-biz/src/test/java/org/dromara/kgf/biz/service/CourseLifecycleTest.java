package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfKitClaim;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.KgfSourceDoc;
import org.dromara.kgf.biz.domain.KgfTrainingKit;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfKitClaimMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSourceDocMapper;
import org.dromara.kgf.biz.mapper.KgfTrainingKitMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 课程下架 / 上架 / 删除的规则：状态机、有订单拒绝、级联删除范围、存储对象清理时机。 */
@Tag("dev")
class CourseLifecycleTest {

    private final KgfCourseMapper courseMapper = mock(KgfCourseMapper.class);
    private final KgfSourceDocMapper docMapper = mock(KgfSourceDocMapper.class);
    private final KgfLessonMapper lessonMapper = mock(KgfLessonMapper.class);
    private final KgfMediaMapper mediaMapper = mock(KgfMediaMapper.class);
    private final KgfDistLinkMapper linkMapper = mock(KgfDistLinkMapper.class);
    private final KgfClickEventMapper clickMapper = mock(KgfClickEventMapper.class);
    private final KgfOrderMapper orderMapper = mock(KgfOrderMapper.class);
    private final KgfTrainingKitMapper kitMapper = mock(KgfTrainingKitMapper.class);
    private final KgfKitClaimMapper claimMapper = mock(KgfKitClaimMapper.class);
    private final KgfMediaStore mediaStore = mock(KgfMediaStore.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);

    private KgfCourse course;
    private KgfCourseLifecycle lifecycle;

    @BeforeAll
    static void registerTables() {
        MpTestSupport.initTables(KgfCourse.class, KgfSourceDoc.class, KgfLesson.class, KgfMedia.class,
            KgfDistLink.class, KgfClickEvent.class, KgfOrder.class, KgfTrainingKit.class, KgfKitClaim.class);
    }

    @BeforeEach
    void setUp() {
        course = new KgfCourse();
        course.setId(9L);
        course.setSourceDocId(90L);
        course.setStatus(KgfCourse.PUBLISHED);
        when(courseMapper.selectById(any(Serializable.class))).thenAnswer(inv -> course);
        when(courseMapper.update(any(), any())).thenReturn(1);
        when(courseMapper.delete(any())).thenReturn(1);
        when(orderMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            Consumer<TransactionStatus> action = inv.getArgument(0);
            action.accept(mock(TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());
        lifecycle = new KgfCourseLifecycle(courseMapper, docMapper, lessonMapper, mediaMapper, linkMapper, clickMapper,
            orderMapper, kitMapper, claimMapper, mediaStore, tx);
    }

    private static KgfMedia audio(String key) {
        KgfMedia media = new KgfMedia();
        media.setObjectKey(key);
        media.setKind(KgfMedia.AUDIO);
        return media;
    }

    // ---- 下架 / 上架 ----

    @Test
    void offlineSwitchesAPublishedCourse() {
        lifecycle.offline(9L);
        verify(courseMapper).update(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"generating", "review", "publishing", "failed", "offline"})
    void onlyAPublishedCourseCanGoOffline(String status) {
        course.setStatus(status);
        ServiceException e = assertThrows(ServiceException.class, () -> lifecycle.offline(9L));
        assertEquals("只有已发布的课程可以下架", e.getMessage());
        verify(courseMapper, never()).update(any(), any());
    }

    @Test
    void onlineSwitchesAnOfflineCourseBackWithoutTouchingContent() {
        course.setStatus(KgfCourse.OFFLINE);
        lifecycle.online(9L);
        verify(courseMapper).update(any(), any());
        verifyNoInteractions(lessonMapper, mediaMapper, mediaStore);
    }

    @ParameterizedTest
    @ValueSource(strings = {"generating", "review", "publishing", "failed", "published"})
    void onlyAnOfflineCourseCanGoOnline(String status) {
        course.setStatus(status);
        ServiceException e = assertThrows(ServiceException.class, () -> lifecycle.online(9L));
        assertEquals("只有已下架的课程可以重新上架", e.getMessage());
        verify(courseMapper, never()).update(any(), any());
    }

    @Test
    void aStatusChangedByAnotherRequestIsReportedInsteadOfOverwritten() {
        when(courseMapper.update(any(), any())).thenReturn(0);
        ServiceException e = assertThrows(ServiceException.class, () -> lifecycle.offline(9L));
        assertEquals("课程状态已变化，请刷新后重试", e.getMessage());
    }

    @Test
    void unknownCourseIsReported() {
        course = null;
        assertEquals("课程不存在", assertThrows(ServiceException.class, () -> lifecycle.offline(9L)).getMessage());
        assertEquals("课程不存在", assertThrows(ServiceException.class, () -> lifecycle.delete(9L)).getMessage());
        assertEquals("课程不存在", assertThrows(ServiceException.class, () -> lifecycle.delete(null)).getMessage());
    }

    // ---- 删除 ----

    @ParameterizedTest
    @ValueSource(strings = {"failed", "review", "offline"})
    void failedReviewAndOfflineCoursesWithoutOrdersAreDeletedWithEverythingTheyOwn(String status) {
        course.setStatus(status);
        when(mediaMapper.selectList(any())).thenReturn(List.of(audio("kgf/9/zh-1.mp3"), audio("kgf/9/en-1.mp3")));
        KgfDistLink link = new KgfDistLink();
        link.setTrackCode("ABCD2345");
        when(linkMapper.selectList(any())).thenReturn(List.of(link));
        KgfTrainingKit kit = new KgfTrainingKit();
        kit.setId(77L);
        when(kitMapper.selectList(any())).thenReturn(List.of(kit));

        lifecycle.delete(9L);

        InOrder order = inOrder(courseMapper, claimMapper, kitMapper, clickMapper, linkMapper, mediaMapper, lessonMapper,
            docMapper, mediaStore);
        order.verify(courseMapper).delete(any());
        order.verify(claimMapper).delete(any());
        order.verify(kitMapper).delete(any());
        order.verify(clickMapper).delete(any());
        order.verify(linkMapper).delete(any());
        order.verify(mediaMapper).delete(any());
        order.verify(lessonMapper).delete(any());
        order.verify(docMapper).deleteById(90L);
        // 存储对象在数据库事务提交之后才清理
        order.verify(mediaStore).deleteQuietly("kgf/9/zh-1.mp3");
        order.verify(mediaStore).deleteQuietly("kgf/9/en-1.mp3");
    }

    @Test
    void aCourseWithoutLinksOrKitsSkipsThoseTables() {
        course.setStatus(KgfCourse.REVIEW);
        when(mediaMapper.selectList(any())).thenReturn(List.of());
        when(linkMapper.selectList(any())).thenReturn(List.of());
        when(kitMapper.selectList(any())).thenReturn(List.of());

        lifecycle.delete(9L);

        verify(courseMapper).delete(any());
        verify(lessonMapper).delete(any());
        verify(clickMapper, never()).delete(any());
        verify(linkMapper, never()).delete(any());
        verify(claimMapper, never()).delete(any());
        verify(kitMapper, never()).delete(any());
        verify(mediaStore, never()).deleteQuietly(anyString());
    }

    @Test
    void aCourseWithOrdersIsNeverDeletedAndNothingIsTouched() {
        course.setStatus(KgfCourse.OFFLINE);
        when(orderMapper.selectCount(any())).thenReturn(3L);

        ServiceException e = assertThrows(ServiceException.class, () -> lifecycle.delete(9L));

        assertTrue(e.getMessage().contains("3 笔订单"));
        assertTrue(e.getMessage().contains("永久保留"));
        verifyNoInteractions(tx, mediaStore);
        verify(courseMapper, never()).delete(any());
        verify(lessonMapper, never()).delete(any());
        verify(mediaMapper, never()).delete(any());
    }

    @Test
    void publishedGeneratingAndPublishingCoursesAreRefusedWithAReason() {
        course.setStatus(KgfCourse.PUBLISHED);
        assertEquals("已发布的课程不能直接删除，请先下架", assertThrows(ServiceException.class, () -> lifecycle.delete(9L)).getMessage());
        course.setStatus(KgfCourse.GENERATING);
        assertTrue(assertThrows(ServiceException.class, () -> lifecycle.delete(9L)).getMessage().contains("正在生成中"));
        course.setStatus(KgfCourse.PUBLISHING);
        assertTrue(assertThrows(ServiceException.class, () -> lifecycle.delete(9L)).getMessage().contains("正在发布中"));
        verify(courseMapper, never()).delete(any());
        verifyNoInteractions(tx, mediaStore);
    }

    @Test
    void ifTheStatusChangesBetweenTheCheckAndTheDeleteNothingIsDeletedAndNoObjectIsRemoved() {
        course.setStatus(KgfCourse.OFFLINE);
        when(mediaMapper.selectList(any())).thenReturn(List.of(audio("kgf/9/zh-1.mp3")));
        when(linkMapper.selectList(any())).thenReturn(List.of());
        when(kitMapper.selectList(any())).thenReturn(List.of());
        when(courseMapper.delete(any())).thenReturn(0);

        ServiceException e = assertThrows(ServiceException.class, () -> lifecycle.delete(9L));

        assertEquals("课程状态已变化，请刷新后重试", e.getMessage());
        verify(lessonMapper, never()).delete(any());
        verify(mediaStore, never()).deleteQuietly(anyString());
    }

    @Test
    void anOrderCreatedAfterTheFirstCheckStillBlocksTheDeleteInsideTheTransaction() {
        course.setStatus(KgfCourse.OFFLINE);
        when(mediaMapper.selectList(any())).thenReturn(List.of(audio("k")));
        when(linkMapper.selectList(any())).thenReturn(List.of());
        when(kitMapper.selectList(any())).thenReturn(List.of());
        when(orderMapper.selectCount(any())).thenReturn(0L, 1L);

        assertThrows(ServiceException.class, () -> lifecycle.delete(9L));

        verify(orderMapper, times(2)).selectCount(any());
        verify(lessonMapper, never()).delete(any());
        verify(mediaStore, never()).deleteQuietly(anyString());
    }

    @Test
    void deleteDoesNotKnowAboutTheLedgerSoEntriesCanNeverBeRemoved() {
        // 存证链条目永不删除：生命周期类的依赖里根本没有存证表的 Mapper
        for (var field : KgfCourseLifecycle.class.getDeclaredFields()) {
            assertTrue(!field.getType().getSimpleName().contains("Ledger"), field.getName());
        }
        assertEquals(List.of("failed", "review", "offline"), KgfCourseLifecycle.DELETABLE);
    }
}
