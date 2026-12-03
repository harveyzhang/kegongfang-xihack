package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.ai.minimax.AsrClient;
import org.dromara.kgf.ai.minimax.SpeechClient;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("dev")
class AudioPreviewTest {
    private final SpeechClient speech = mock(SpeechClient.class);

    @ParameterizedTest
    @ValueSource(ints = {2, 20})
    void oneSupplierCallReturnsActualCappedAudioWithoutPadding(int seconds) throws Exception {
        when(speech.synthesize(any(), any())).thenReturn(new SpeechResult(tone(seconds), "wav", 32_000, 9, List.of()));
        var service = service(new VoicePreviewAudioPreparer(new KgfMediaInspector("ffprobe", "ffmpeg", 10), "ffmpeg"));

        var preview = service.preview("试听内容", "zh", "KgfCloneTest01");

        assertEquals("wav", preview.format());
        assertEquals(Math.min(8, seconds) * 1000L, preview.durationMs());
        try (var decoded = AudioSystem.getAudioInputStream(new ByteArrayInputStream(preview.audio()))) {
            assertEquals(32_000, decoded.getFormat().getSampleRate());
            byte[] pcm = decoded.readAllBytes();
            assertEquals(Math.min(8, seconds) * 32_000L * 2, pcm.length);
            long signal = 0;
            for (int i = 0; i + 1 < pcm.length; i += 2) {
                if (Math.abs((short) ((pcm[i] & 0xff) | pcm[i + 1] << 8)) > 32) signal++;
            }
            assertTrue(signal > pcm.length / 2 * 0.9, "真实试听不能被静音填充或替换");
        }
        var request = ArgumentCaptor.forClass(SpeechRequest.class);
        verify(speech, times(1)).synthesize(any(), request.capture());
        assertEquals("KgfCloneTest01", request.getValue().voiceId());
        verifyNoMoreInteractions(speech);
    }

    @Test
    void unavailableFfmpegFailsWithoutCallingSupplierAgain() {
        when(speech.synthesize(any(), any())).thenReturn(new SpeechResult(tone(2), "wav", 2_000, 9, List.of()));
        var service = service(new VoicePreviewAudioPreparer(new KgfMediaInspector("ffprobe", "ffmpeg", 10),
            "missing-kgf-preview-ffmpeg"));
        ServiceException failure = assertThrows(ServiceException.class,
            () -> service.preview("试听内容", "zh", "KgfCloneTest01"));
        assertFalse(failure.getMessage().isBlank());
        verify(speech, times(1)).synthesize(any(), any());
        verifyNoMoreInteractions(speech);
    }

    private KgfAudioService service(VoicePreviewAudioPreparer preparer) {
        return new KgfAudioService(mock(KgfCourseMapper.class), mock(KgfLessonMapper.class), mock(KgfMediaMapper.class),
            speech, mock(AsrClient.class), mock(KgfMediaStore.class), mock(KgfVoiceResolver.class), preparer);
    }

    /** 完全本地的有声 PCM fixture，无真人样本或供应商调用。 */
    private static byte[] tone(int seconds) {
        int samples = seconds * 32_000;
        var wav = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + samples * 2);
        wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1);
        wav.putInt(32_000).putInt(64_000).putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(samples * 2);
        for (int i = 0; i < samples; i++) wav.putShort((short) (5_000 * Math.sin(2 * Math.PI * 440 * i / 32_000)));
        return wav.array();
    }
}
