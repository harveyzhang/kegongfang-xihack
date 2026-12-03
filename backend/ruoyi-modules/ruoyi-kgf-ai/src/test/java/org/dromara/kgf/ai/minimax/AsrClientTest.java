package org.dromara.kgf.ai.minimax;

import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.dromara.kgf.ai.minimax.asr.AsrRequest;
import org.dromara.kgf.ai.minimax.asr.AsrResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@Tag("dev")
class AsrClientTest extends ClientTestSupport {

    private AsrClient client;

    @BeforeEach
    void createClient() {
        client = new AsrClient(transport, props, runner);
    }

    @Test
    void uploadsAudioAsMultipartWithLanguageHeader() {
        stub.on(AsrClient.PATH, Reply.json(200, "{\"text\":\"这门课适合谁？\",\"duration\":3.6}"));
        AsrResult result = client.transcribe(AiCallMeta.scene("test.asr"),
            new AsrRequest("RIFF-test".getBytes(StandardCharsets.UTF_8), "q.wav", "audio/wav", "zh"));
        assertEquals("这门课适合谁？", result.text());
        assertEquals(3.6, result.durationSeconds());
        StubServer.Request request = stub.requests().get(0);
        assertTrue(request.header("Content-Type").startsWith("multipart/form-data; boundary="));
        assertEquals("zh", request.header("language"));
        assertTrue(request.body().contains("name=\"model\"\r\n\r\nasr-1.0\r\n"));
        assertTrue(request.body().contains("name=\"response_format\"\r\n\r\njson\r\n"));
        assertTrue(request.body().contains("filename=\"q.wav\"\r\nContent-Type: audio/wav\r\n\r\nRIFF-test\r\n"));
        verify(recorder).success(any(), eq("这门课适合谁？"), anyLong(), eq(4), eq(0), eq(new BigDecimal("0.0025")));
    }

    @Test
    void autoLanguageSendsNoLanguageHeader() {
        stub.on(AsrClient.PATH, Reply.json(200, "{\"text\":\"hello\",\"duration\":1.0}"));
        client.transcribe(AiCallMeta.scene("test.asr"), new AsrRequest(new byte[]{1}, "a.mp3", "audio/mpeg", null));
        assertNull(stub.requests().get(0).header("language"));
    }
}
