package org.dromara.kgf.biz.qa;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.*;
import org.dromara.kgf.biz.domain.vo.PublicCourseVo;
import org.dromara.kgf.biz.domain.vo.PublicLessonVo;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.service.KgfMediaInspector;
import org.dromara.kgf.biz.service.KgfPublicService;
import org.dromara.kgf.biz.service.KgfVoiceResolver;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.springframework.mock.web.MockMultipartFile;
import java.util.function.Supplier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class KgfQaServiceTest {
    @Test void anonymousSessionUsesPersistedTenantAndRejectsLongRecordingBeforeAsr() {
        var props = new KgfQaProperties(); props.setEnabled(true);
        var ai = new MiniMaxProperties(); ai.setApiKey("fixture-key");
        var courses = mock(KgfPublicService.class); var mapper = mock(KgfCourseMapper.class);
        var stored = new KgfCourse(); stored.setId(1L); stored.setTenantId("persisted-tenant"); when(mapper.selectById(1L)).thenReturn(stored);
        var asr = mock(AsrClient.class); var inspector = mock(KgfMediaInspector.class);
        when(inspector.inspect(eq("voice"), eq("audio/wav"), any())).thenReturn(new KgfMediaInspector.Inspection(31L));
        var service = new KgfQaService(props, ai, new QaSessionStore(props), courses, mapper, mock(MiniMaxStreamingClient.class), asr,
            mock(SpeechClient.class), inspector, mock(KgfVoiceResolver.class));
        try (var tenants = mockStatic(TenantHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            tenants.when(() -> TenantHelper.ignore(any(Supplier.class))).thenAnswer(call -> ((Supplier<?>) call.getArgument(0)).get());
            var session = service.create(1L, "zh", "ip");
            assertEquals("persisted-tenant", session.tenantId);
            var file = new MockMultipartFile("file", "client-name.wav", "audio/wav", new byte[] {1, 2});
            assertThrows(ServiceException.class, () -> service.transcribe(1L, session.id, file, "ip"));
            verifyNoInteractions(asr);
        }
    }
    @Test void failedSpeechDoesNotRepeatTheQuestion() {
        var props = new KgfQaProperties(); props.setEnabled(true);
        var ai = new MiniMaxProperties(); ai.setApiKey("fixture-key");
        var store = new QaSessionStore(props); var session = store.create(1L, "zh", "tenant", "ip");
        String segment = store.storeSegment(session, "已经得到的回答。");
        var chat = mock(MiniMaxStreamingClient.class); var speech = mock(SpeechClient.class);
        when(speech.synthesize(any(), any())).thenThrow(new IllegalStateException("provider failure"));
        var mapper = mock(KgfCourseMapper.class);
        var stored = new KgfCourse(); stored.setId(1L); stored.setTenantId("tenant"); stored.setCreateBy(99L); stored.setStatus("published");
        when(mapper.selectById(1L)).thenReturn(stored);
        var voices = mock(KgfVoiceResolver.class);
        when(voices.forCourse(stored, "zh")).thenReturn(new KgfVoiceResolver.Selection("male-default", "provider", null, null, null, null));
        var service = new KgfQaService(props, ai, store, mock(KgfPublicService.class), mapper, chat,
            mock(AsrClient.class), speech, mock(KgfMediaInspector.class), voices);
        try (var tenants = mockStatic(TenantHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            tenants.when(() -> TenantHelper.dynamic(eq("tenant"), any(Supplier.class))).thenAnswer(call -> ((Supplier<?>) call.getArgument(1)).get());
            assertThrows(IllegalStateException.class, () -> service.speech(1L, session.id, segment, "ip"));
            verify(speech, times(1)).synthesize(any(), any()); verifyNoInteractions(chat);
        }
    }
    @Test void defaultDisabledNeverReadsCourseOrCallsProviders() {
        var courses = mock(KgfPublicService.class); var chat = mock(MiniMaxStreamingClient.class);
        var props = new KgfQaProperties(); var ai = new MiniMaxProperties(); ai.setApiKey("test-key");
        var service = new KgfQaService(props, ai, new QaSessionStore(props), courses, mock(KgfCourseMapper.class), chat,
            mock(AsrClient.class), mock(SpeechClient.class), mock(KgfMediaInspector.class), mock(KgfVoiceResolver.class));
        assertFalse(service.availability().enabled());
        assertThrows(ServiceException.class, () -> service.create(1L, "zh", "ip"));
        verifyNoInteractions(courses, chat);
    }
    @Test void missingKeyStaysUnavailableAndQuestionLengthIsCheckedBeforeProvider() {
        var props = new KgfQaProperties(); props.setEnabled(true);
        var ai = new MiniMaxProperties(); var chat = mock(MiniMaxStreamingClient.class);
        var service = new KgfQaService(props, ai, new QaSessionStore(props), mock(KgfPublicService.class), mock(KgfCourseMapper.class), chat,
            mock(AsrClient.class), mock(SpeechClient.class), mock(KgfMediaInspector.class), mock(KgfVoiceResolver.class));
        assertFalse(service.availability().enabled());
        ai.setApiKey("test-key");
        assertThrows(ServiceException.class, () -> service.prepare(1L, "token", "x".repeat(501), "ip"));
        verifyNoInteractions(chat);
    }
    @Test void invalidPublishedOrRevokedCourseCannotCreateSession() {
        var props = new KgfQaProperties(); props.setEnabled(true);
        var ai = new MiniMaxProperties(); ai.setApiKey("test-key");
        var courses = mock(KgfPublicService.class); when(courses.course(1L, "zh")).thenThrow(new ServiceException("课程已下架或授权已失效"));
        var mapper = mock(KgfCourseMapper.class); var chat = mock(MiniMaxStreamingClient.class);
        var service = new KgfQaService(props, ai, new QaSessionStore(props), courses, mapper, chat, mock(AsrClient.class), mock(SpeechClient.class), mock(KgfMediaInspector.class), mock(KgfVoiceResolver.class));
        assertThrows(ServiceException.class, () -> service.create(1L, "zh", "ip"));
        verifyNoInteractions(mapper, chat);
    }
    @Test void contextUsesOnlyPublicCourseTextAndRemovesInternalAnchors() {
        var course = new PublicCourseVo(1L, "课程", "简介", 0, null, List.of("zh"),
            List.of(new PublicLessonVo(1, "课节", "课程正文[P123]", null, 0, List.of())), null, "AI");
        assertEquals("课程\n简介\n课节\n课程正文", KgfQaService.context(course));
    }
}
