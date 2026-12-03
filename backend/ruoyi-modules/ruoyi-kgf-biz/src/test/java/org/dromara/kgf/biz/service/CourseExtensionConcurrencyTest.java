package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.*;
import org.dromara.kgf.biz.domain.bo.UpdateLessonsBo;
import org.dromara.kgf.biz.mapper.*;
import org.dromara.kgf.biz.support.CourseFixtures;
import org.dromara.kgf.biz.support.CourseJson;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Serializable;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 外部试听期间另一个请求已保存配乐，之后的课程修改必须读取锁内最新记录。 */
@Tag("dev")
class CourseExtensionConcurrencyTest {
    private final KgfCourseMapper courses = mock(KgfCourseMapper.class);
    private final KgfSourceDocMapper docs = mock(KgfSourceDocMapper.class);
    private final KgfLessonMapper lessons = mock(KgfLessonMapper.class);
    private final KgfAvatarService avatars = mock(KgfAvatarService.class);
    private final KgfAudioService audio = mock(KgfAudioService.class);
    private final KgfVoiceResolver voices = mock(KgfVoiceResolver.class);
    private static final String EVIDENCE = "male-default|Chinese (Mandarin)_Gentleman";
    private static final String FINGERPRINT = org.dromara.kgf.biz.support.LedgerCrypto.sha256Hex("zh|male-default|试听文字|" + EVIDENCE);
    private final ComplianceService compliance = mock(ComplianceService.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private KgfCourseService service;
    private KgfCourse latest;

    @BeforeAll
    static void tables() { MpTestSupport.initTables(KgfCourse.class, KgfLesson.class, KgfSourceDoc.class); }

    @BeforeEach
    void setup() {
        KgfCourse stale = course("old");
        latest = course("new");
        when(courses.selectById(any(Serializable.class))).thenReturn(stale);
        when(courses.selectOne(any())).thenReturn(latest);
        when(courses.update(any(), any())).thenReturn(1);
        when(audio.preview(any(), any(), any())).thenReturn(new KgfAudioService.Preview(new byte[]{1}, "mp3", 1000));
        when(voices.forCurrentCourse(any(), any(), any())).thenReturn(new KgfVoiceResolver.Selection("male-default",
            "Chinese (Mandarin)_Gentleman", null, null, null, null));
        when(avatars.genderOf(any())).thenReturn("");
        when(lessons.selectCount(any())).thenReturn(3L);
        KgfSourceDoc doc = new KgfSourceDoc(); doc.setId(3L); doc.setParaCount(5);
        when(docs.selectById(any(Serializable.class))).thenReturn(doc);
        when(compliance.recheck(any(), any(), any(), any(), any())).thenReturn(CourseJson.mapper().createObjectNode());
        doAnswer(inv -> { inv.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class)); return null; })
            .when(tx).executeWithoutResult(any());
        service = new KgfCourseService(courses, docs, lessons, mock(KgfMediaMapper.class), avatars,
            mock(KgfMediaAssetService.class), compliance, mock(KgfCoursePipeline.class), mock(KgfPublishPipeline.class),
            audio, voices, mock(KgfPipelineRunner.class), tx);
    }

    @Test
    void previewCompletionPreservesConcurrentlySavedBackgroundMusic() {
        service.previewVoice(100L, "zh", "male-default", "试听文字");
        assertEquals("new", writtenExt().path("backgroundMusic").path("mediaId").asText());
        assertFalse(writtenExt().path("voicePreviewConfirmed").asBoolean());
    }

    @Test
    void confirmationPreservesFreshMusicAndUsesFreshPreviewFingerprint() {
        service.confirmVoicePreview(100L, "zh", "male-default", FINGERPRINT);
        assertEquals("new", writtenExt().path("backgroundMusic").path("mediaId").asText());
        assertTrue(writtenExt().path("voicePreviewConfirmed").asBoolean());
        var ext = (com.fasterxml.jackson.databind.node.ObjectNode) CourseJson.readOrNull(latest.getExtJson());
        ((com.fasterxml.jackson.databind.node.ObjectNode) ext.path("lastVoicePreview")).put("fingerprint", "newer");
        latest.setExtJson(ext.toString());
        assertThrows(ServiceException.class, () -> service.confirmVoicePreview(100L, "zh", "male-default", FINGERPRINT));
    }

    @Test
    void editingLessonsPreservesFreshMusicAndInvalidatesOnlyPreviewFields() {
        service.updateLessons(100L, edit());
        JsonNode ext = writtenExt();
        assertEquals("new", ext.path("backgroundMusic").path("mediaId").asText());
        assertFalse(ext.path("voicePreviewConfirmed").asBoolean());
        assertFalse(ext.has("lastVoicePreview"));
    }

    @Test
    void previewCannotWriteItsOldResultAfterCourseStartsPublishing() {
        latest.setStatus(KgfCourse.PUBLISHING);
        assertThrows(ServiceException.class, () -> service.previewVoice(100L, "zh", "male-default", "试听文字"));
        verify(courses, never()).update(any(), any());
    }

    @Test
    void confirmationAndLessonEditsRecheckLockedStatusBeforeWriting() {
        latest.setStatus(KgfCourse.PUBLISHED);
        assertThrows(ServiceException.class, () -> service.confirmVoicePreview(100L, "zh", "male-default", "fingerprint"));
        assertThrows(ServiceException.class, () -> service.updateLessons(100L, edit()));
        verify(courses, never()).update(any(), any());
        verify(lessons, never()).update(any(), any());
    }

    @Test
    void publicationCannotUseAConfirmationClearedByConcurrentEditing() {
        KgfCourse stale = course("old");
        var confirmed = KgfPublishPipeline.extOf(stale); confirmed.put("voicePreviewConfirmed", true); stale.setExtJson(confirmed.toString());
        when(courses.selectById(any(Serializable.class))).thenReturn(stale);
        when(lessons.selectList(any())).thenReturn(java.util.List.of(new KgfLesson()));
        var cleared = KgfPublishPipeline.extOf(latest); cleared.put("voicePreviewConfirmed", false); latest.setExtJson(cleared.toString());
        assertThrows(ServiceException.class, () -> service.publish(100L, null));
        verify(courses, never()).update(any(), any());
    }

    @Test
    void tamperAndRestoreOnlyChangeTheirOwnJsonField() {
        KgfCourse stale = course("old"); stale.setStatus(KgfCourse.PUBLISHED);
        latest.setStatus(KgfCourse.PUBLISHED);
        when(courses.selectById(any(Serializable.class))).thenReturn(stale);
        KgfLesson lesson = new KgfLesson(); lesson.setId(200L); lesson.setScript("示例讲稿");
        when(lessons.selectOne(any())).thenReturn(lesson);
        assertTrue(service.tamper(100L, true));
        assertTrue(latestUpdate().getSqlSet().contains("JSON_SET"));
        assertTrue(latestUpdate().getSqlSet().contains("'$.tamper'"));
        assertFalse(latestUpdate().getParamNameValuePairs().values().stream()
            .anyMatch(value -> value instanceof String text && text.contains("backgroundMusic")));
        stale.setExtJson("{\"backgroundMusic\":{\"mediaId\":\"old\"},\"tamper\":{\"original\":\"示\"}}");
        lesson.setScript("＊例讲稿");
        assertFalse(service.tamper(100L, false));
        assertTrue(latestUpdate().getSqlSet().contains("JSON_REMOVE"));
    }

    @Test
    void tamperDoesNotWriteAfterCourseWasTakenOffline() {
        KgfCourse stale = course("old"); stale.setStatus(KgfCourse.PUBLISHED);
        when(courses.selectById(any(Serializable.class))).thenReturn(stale);
        latest.setStatus(KgfCourse.OFFLINE);
        KgfLesson lesson = new KgfLesson(); lesson.setId(200L); lesson.setScript("示例讲稿");
        when(lessons.selectOne(any())).thenReturn(lesson);
        assertThrows(ServiceException.class, () -> service.tamper(100L, true));
        verify(courses, never()).update(any(), any());
        verify(lessons, never()).update(any(), any());
    }

    private static KgfCourse course(String mediaId) {
        KgfCourse course = new KgfCourse(); course.setId(100L); course.setSourceDocId(3L); course.setStatus(KgfCourse.REVIEW);
        course.setTitle("课程"); course.setSummary(""); course.setCardsJson("[]"); course.setComplianceJson("{}");
        course.setExtJson("{\"backgroundMusic\":{\"mediaId\":\"" + mediaId + "\"},\"voiceProfileId\":\"male-default\","
            + "\"lastVoicePreview\":{\"lang\":\"zh\",\"voiceId\":\"male-default\",\"text\":\"试听文字\",\"selectionEvidence\":\"" + EVIDENCE
            + "\",\"fingerprint\":\"" + FINGERPRINT + "\"}}");
        return course;
    }

    private static UpdateLessonsBo edit() {
        UpdateLessonsBo bo = new UpdateLessonsBo(); bo.setLessons(CourseFixtures.course().get("lessons")); return bo;
    }

    private JsonNode writtenExt() {
        LambdaUpdateWrapper<KgfCourse> last = latestUpdate();
        last.getSqlSet();
        return last.getParamNameValuePairs().values().stream().filter(String.class::isInstance).map(String.class::cast)
            .filter(value -> value.contains("\"backgroundMusic\""))
            .map(CourseJson::readOrNull).findFirst().orElseThrow();
    }

    private LambdaUpdateWrapper<KgfCourse> latestUpdate() {
        ArgumentCaptor<LambdaUpdateWrapper<KgfCourse>> update = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(courses, atLeastOnce()).update(any(), update.capture());
        return update.getValue();
    }
}
