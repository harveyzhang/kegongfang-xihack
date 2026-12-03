package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.dromara.kgf.ai.minimax.music.MusicRequest;
import org.dromara.kgf.ai.minimax.music.MusicResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@Tag("dev")
class MusicClientTest extends ClientTestSupport {

    private MusicClient client;

    @BeforeEach
    void createClient() {
        client = new MusicClient(transport, props, runner);
    }

    @Test
    void generatesInstrumentalTrackWithMusicKey() throws IOException {
        props.getApiKeys().put("music", "mplan-key");
        stub.on(MusicClient.PATH, Reply.json(200,
            "{\"data\":{\"audio\":\"fffb\",\"status\":2},\"extra_info\":{\"music_duration\":30000,\"audio_format\":\"mp3\"},\"base_resp\":{\"status_code\":0}}"));
        MusicResult result = client.generate(AiCallMeta.scene("test.music"), new MusicRequest("轻快钢琴，适合课程背景"));
        assertArrayEquals(new byte[]{(byte) 0xff, (byte) 0xfb}, result.audio());
        assertEquals(30000, result.durationMs());
        assertEquals("Bearer mplan-key", stub.requests().get(0).authorization());
        JsonNode sent = sentBody(0);
        assertEquals("music-3.0", sent.path("model").asText());
        assertTrue(sent.path("is_instrumental").asBoolean());
        assertEquals("hex", sent.path("output_format").asText());
        verify(recorder).success(any(), contains("durationMs=30000"), anyLong(), eq(0), eq(1), eq(new BigDecimal("1.0000")));
    }

    @Test
    void refusalIsRecordedAsFailure() {
        stub.on(MusicClient.PATH, Reply.json(200,
            "{\"base_resp\":{\"status_code\":2013,\"status_msg\":\"invalid params, model not available\"}}"));
        AiApiException e = assertThrows(AiApiException.class,
            () -> client.generate(AiCallMeta.scene("test.music"), new MusicRequest("钢琴")));
        assertEquals("2013", e.getCode());
        verify(recorder).failure(any(), anyLong(), contains("2013"));
    }
}
