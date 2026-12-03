package org.dromara.kgf.biz.qa;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.minimax.*;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.service.*;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class KgfQaVoiceTest {
    private final KgfCourseMapper mapper = mock(KgfCourseMapper.class);
    private final KgfVoiceResolver voices = mock(KgfVoiceResolver.class);
    private final SpeechClient speech = mock(SpeechClient.class);
    private final KgfCourse course = new KgfCourse();
    private KgfQaService service;
    private QaSessionStore.Session session;
    private String segment;
    private MockedStatic<TenantHelper> tenant;

    @BeforeEach void setup() {
        var props = new KgfQaProperties(); props.setEnabled(true);
        var ai = new MiniMaxProperties(); ai.setApiKey("fixture-key");
        var sessions = new QaSessionStore(props);
        session = sessions.create(1L, "zh", "tenant", "ip");
        segment = sessions.storeSegment(session, "这是本课程讲师的回答。");
        course.setId(1L); course.setTenantId("tenant"); course.setCreateBy(99L); course.setStatus("published");
        course.setExtJson("{\"voiceProfileId\":\"personal:7\"}");
        when(mapper.selectById(1L)).thenReturn(course);
        when(voices.forCourse(course, "zh")).thenReturn(new KgfVoiceResolver.Selection("personal:7", "KgfProvider007", 7L, 10L, 1, 12L));
        when(speech.synthesize(any(), any())).thenReturn(new SpeechResult(new byte[]{1, 2}, "mp3", 1000, 10, List.of()));
        service = new KgfQaService(props, ai, sessions, mock(KgfPublicService.class), mapper,
            mock(MiniMaxStreamingClient.class), mock(AsrClient.class), speech, mock(KgfMediaInspector.class), voices);
        tenant = mockStatic(TenantHelper.class, withSettings().mockMaker(org.mockito.MockMakers.INLINE));
        tenant.when(() -> TenantHelper.dynamic(eq("tenant"), any(Supplier.class)))
            .thenAnswer(call -> ((Supplier<?>) call.getArgument(1)).get());
    }

    @AfterEach void close() { tenant.close(); }

    @Test void anonymousQaUsesTheStoredCourseOwnersConfirmedVoice() {
        assertArrayEquals(new byte[]{1, 2}, service.speech(1L, session.id, segment, "ip"));
        var request = org.mockito.ArgumentCaptor.forClass(SpeechRequest.class);
        verify(speech).synthesize(any(), request.capture());
        assertEquals("KgfProvider007", request.getValue().voiceId());
        verify(voices, times(2)).forCourse(course, "zh");
    }

    @Test void revokedVoiceIsRejectedBeforePaidSpeech() {
        when(voices.forCourse(course, "zh")).thenThrow(new ServiceException("本人音色已撤回"));
        assertThrows(ServiceException.class, () -> service.speech(1L, session.id, segment, "ip"));
        verifyNoInteractions(speech);
    }

    @Test void revocationDuringSpeechDiscardsTheAudioResponse() {
        when(speech.synthesize(any(), any())).thenAnswer(call -> {
            when(voices.forCourse(course, "zh")).thenThrow(new ServiceException("本人音色已撤回"));
            return new SpeechResult(new byte[]{1, 2}, "mp3", 1000, 10, List.of());
        });
        assertThrows(ServiceException.class, () -> service.speech(1L, session.id, segment, "ip"));
        verify(speech, times(1)).synthesize(any(), any());
    }

    @Test void storedTenantOrPublicationChangeCannotReuseAnOldQaSession() {
        course.setTenantId("other-tenant");
        assertThrows(ServiceException.class, () -> service.speech(1L, session.id, segment, "ip"));
        course.setTenantId("tenant"); course.setStatus("offline");
        assertThrows(ServiceException.class, () -> service.speech(1L, session.id, segment, "ip"));
        verifyNoInteractions(speech);
    }
}
