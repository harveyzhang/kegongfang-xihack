package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.ai.minimax.speech.SubtitleSegment;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@Tag("dev")
class SpeechClientTest extends ClientTestSupport {

    private SpeechClient client;

    @BeforeEach
    void createClient() {
        client = new SpeechClient(transport, props, runner);
    }

    @Test
    void synthesizesChineseWithConfiguredVoiceAndSubtitles() throws IOException {
        stub.on("/files/sub.json", Reply.json(200, """
            [{"text":"欢迎学习。","time_begin":0,"time_end":1200.4,"text_begin":0,"text_end":5},
             {"text":"今天讲安全检查。","time_begin":1200.4,"time_end":3050,"text_begin":5,"text_end":13}]
            """));
        stub.on(SpeechClient.PATH, Reply.json(200, """
            {"data":{"audio":"494433","subtitle_file":"%s/files/sub.json","status":2},
             "extra_info":{"audio_length":3050,"audio_format":"mp3","usage_characters":26},
             "trace_id":"t1","base_resp":{"status_code":0,"status_msg":"success"}}
            """.formatted(stub.baseUrl())));
        SpeechResult result = client.synthesize(AiCallMeta.scene("test.speech"),
            SpeechRequest.of("欢迎学习。今天讲安全检查。", "zh"));
        assertArrayEquals(new byte[]{0x49, 0x44, 0x33}, result.audio());
        assertEquals("mp3", result.format());
        assertEquals(3050, result.durationMs());
        assertEquals(26, result.billedChars());
        assertEquals(List.of(new SubtitleSegment("欢迎学习。", 0, 1200), new SubtitleSegment("今天讲安全检查。", 1200, 3050)),
            result.subtitles());

        JsonNode sent = sentBody(0);
        assertEquals("speech-2.8-turbo", sent.path("model").asText());
        assertEquals("Chinese (Mandarin)_News_Anchor", sent.path("voice_setting").path("voice_id").asText());
        assertEquals("Chinese", sent.path("language_boost").asText());
        assertTrue(sent.path("subtitle_enable").asBoolean());
        assertEquals("hex", sent.path("output_format").asText());
        assertEquals("mp3", sent.path("audio_setting").path("format").asText());
        verify(recorder).success(argThat(c -> "test.speech".equals(c.scene()) && c.inputChars() == 13),
            contains("durationMs=3050"), anyLong(), eq(26), eq(0), eq(new BigDecimal("0.0052")));
    }

    @Test
    void englishUsesEnglishVoiceAndBoostWithoutSubtitleFile() throws IOException {
        stub.on(SpeechClient.PATH, Reply.json(200,
            "{\"data\":{\"audio\":\"00\"},\"extra_info\":{\"audio_length\":10,\"usage_characters\":5},\"base_resp\":{\"status_code\":0}}"));
        SpeechResult result = client.synthesize(AiCallMeta.scene("test.speech"), SpeechRequest.of("Hello", "en"));
        assertTrue(result.subtitles().isEmpty());
        JsonNode sent = sentBody(0);
        assertEquals("English_Graceful_Lady", sent.path("voice_setting").path("voice_id").asText());
        assertEquals("English", sent.path("language_boost").asText());
    }

    @Test
    void unknownLanguageWithoutVoiceFailsBeforeCallingAndIsRecorded() {
        assertThrows(IllegalArgumentException.class,
            () -> client.synthesize(AiCallMeta.scene("test.speech"), SpeechRequest.of("Bonjour", "fr")));
        verify(recorder).failure(any(), anyLong(), contains("fr"));
        assertTrue(stub.requests().isEmpty());
    }

    private static final String SPEECH_OK = """
        {"data":{"audio":"494433","subtitle_file":"%s/files/sub.json","status":2},
         "extra_info":{"audio_length":3050,"audio_format":"mp3","usage_characters":26},
         "trace_id":"t1","base_resp":{"status_code":0,"status_msg":"success"}}
        """;

    @Test
    void aSubtitleDownloadFailureAfterBilledSynthesisStillRecordsOneSuccessRowWithItsCost() {
        stub.on("/files/sub.json", Reply.json(500, "{}"));
        stub.on(SpeechClient.PATH, Reply.json(200, SPEECH_OK.formatted(stub.baseUrl())));

        SpeechResult result = client.synthesize(AiCallMeta.scene("test.speech"), SpeechRequest.of("欢迎学习。今天讲安全检查。", "zh"));

        // 已付费的合成不会因为字幕文件取不到而记成失败；字幕降级为空，调用方按句子切分估算
        assertArrayEquals(new byte[]{0x49, 0x44, 0x33}, result.audio());
        assertTrue(result.subtitles().isEmpty());
        verify(recorder).success(argThat(c -> "test.speech".equals(c.scene())), contains("subtitleFile=true"), anyLong(),
            eq(26), eq(0), eq(new BigDecimal("0.0052")));
        verify(recorder, never()).failure(any(), anyLong(), any());
        long synthesisCalls = stub.requests().stream().filter(r -> SpeechClient.PATH.equals(r.path())).count();
        assertEquals(1, synthesisCalls, "不能为了字幕再付一次合成费用");
        assertEquals(2, stub.requests().stream().filter(r -> "/files/sub.json".equals(r.path())).count(), "字幕下载重试一次");
    }

    @Test
    void aTransientSubtitleFailureIsRetriedAndTheSubtitlesStillArrive() {
        stub.on("/files/sub.json", Reply.json(500, "{}"),
            Reply.json(200, "[{\"text\":\"欢迎学习。\",\"time_begin\":0,\"time_end\":1200}]"));
        stub.on(SpeechClient.PATH, Reply.json(200, SPEECH_OK.formatted(stub.baseUrl())));

        SpeechResult result = client.synthesize(AiCallMeta.scene("test.speech"), SpeechRequest.of("欢迎学习。", "zh"));

        assertEquals(List.of(new SubtitleSegment("欢迎学习。", 0, 1200)), result.subtitles());
        verify(recorder).success(any(), any(), anyLong(), eq(26), eq(0), eq(new BigDecimal("0.0052")));
        verify(recorder, never()).failure(any(), anyLong(), any());
    }

    @Test
    void aNullLanguageWithAnExplicitVoiceIsSentAsAutoInsteadOfThrowing() throws IOException {
        stub.on(SpeechClient.PATH, Reply.json(200,
            "{\"data\":{\"audio\":\"00\"},\"extra_info\":{\"audio_length\":10,\"usage_characters\":5},\"base_resp\":{\"status_code\":0}}"));

        client.synthesize(AiCallMeta.scene("test.speech"), new SpeechRequest("Hello", null, "Some_Voice", null));

        assertEquals("auto", sentBody(0).path("language_boost").asText());
        assertEquals("Some_Voice", sentBody(0).path("voice_setting").path("voice_id").asText());
    }

    @Test
    void synthesisWithoutATenantIsRefusedBeforeAnyHttpCall() {
        SpeechClient noTenant = new SpeechClient(transport, props,
            new org.dromara.kgf.ai.run.AiCallRunner(recorder, org.dromara.kgf.ai.run.AiTenantContext.fixed(null)));
        assertThrows(IllegalStateException.class,
            () -> noTenant.synthesize(AiCallMeta.scene("test.speech"), SpeechRequest.of("你好", "zh")));
        assertTrue(stub.requests().isEmpty(), "没有租户上下文时不能发起付费的合成调用");
        verify(recorder, never()).failure(any(), anyLong(), any());
        verify(recorder, never()).success(any(), any(), anyLong(), any(), any(), any());
    }
}
