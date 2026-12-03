package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 重试策略：创建类请求（视频、音乐的 POST）只重试明确「未受理」的失败（HTTP 429、1002），
 * 其余失败无法确认对方是否已受理，重发会产生重复的付费任务；查询、下载与其他能力照常重试可重试的错误。
 */
@Tag("dev")
class MiniMaxTransportRetryTest extends ClientTestSupport {

    private static final Reply UNAVAILABLE = Reply.json(503, "{\"error\":{\"message\":\"upstream unavailable\"}}");
    private static final Reply CREATED = Reply.json(200, "{\"task_id\":\"t1\",\"base_resp\":{\"status_code\":0}}");

    @Test
    void videoPostIsNotRetriedAfterServerError() {
        stub.on("/v1/video_generation", UNAVAILABLE, CREATED);
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.postJson(Capability.VIDEO, "/v1/video_generation", Map.of()));
        assertEquals("503", e.getCode());
        assertEquals(1, stub.requests().size());
    }

    @Test
    void musicPostIsNotRetriedAfterAmbiguousBaseRespCode() {
        stub.on("/v1/music_generation",
            Reply.json(200, "{\"base_resp\":{\"status_code\":1000,\"status_msg\":\"unknown error\"}}"), CREATED);
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.postJson(Capability.MUSIC, "/v1/music_generation", Map.of()));
        assertEquals("1000", e.getCode());
        assertEquals(1, stub.requests().size());
    }

    @Test
    void videoPostStillRetriesRateLimitCode1002() {
        stub.on("/v1/video_generation",
            Reply.json(200, "{\"base_resp\":{\"status_code\":1002,\"status_msg\":\"rate limit\"}}"), CREATED);
        JsonNode root = transport.postJson(Capability.VIDEO, "/v1/video_generation", Map.of());
        assertEquals("t1", root.path("task_id").asText());
        assertEquals(2, stub.requests().size());
    }

    @Test
    void videoPostStillRetriesHttp429() {
        stub.on("/v1/video_generation", Reply.json(429, "{\"error\":{\"message\":\"too many requests\"}}"), CREATED);
        JsonNode root = transport.postJson(Capability.VIDEO, "/v1/video_generation", Map.of());
        assertEquals("t1", root.path("task_id").asText());
        assertEquals(2, stub.requests().size());
    }

    @Test
    void videoGetIsRetriedAfterServerError() {
        stub.on("/v1/query/video_generation", UNAVAILABLE,
            Reply.json(200, "{\"status\":\"Success\",\"base_resp\":{\"status_code\":0}}"));
        JsonNode root = transport.getJson(Capability.VIDEO, "/v1/query/video_generation");
        assertEquals("Success", root.path("status").asText());
        assertEquals(2, stub.requests().size());
        assertEquals("GET", stub.requests().get(1).method());
    }

    @Test
    void chatPostIsRetriedAfterServerError() {
        stub.on("/v1/echo", UNAVAILABLE, Reply.json(200, "{\"value\":7,\"base_resp\":{\"status_code\":0}}"));
        assertEquals(7, transport.postJson(Capability.CHAT, "/v1/echo", Map.of()).path("value").asInt());
        assertEquals(2, stub.requests().size());
    }

    @Test
    void retryStopsAfterConfiguredAttempts() {
        props.setMaxRetries(1);
        stub.on("/v1/echo", UNAVAILABLE);
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.postJson(Capability.CHAT, "/v1/echo", Map.of()));
        assertEquals("503", e.getCode());
        assertTrue(e.isRetryable());
        assertEquals(2, stub.requests().size());
    }

    @Test
    void rateLimitedPlainTextBodyIsRetried() {
        stub.on("/v1/echo", new Reply(429, "Too Many Requests".getBytes(StandardCharsets.UTF_8), "text/plain"),
            Reply.json(200, "{\"value\":7,\"base_resp\":{\"status_code\":0}}"));
        JsonNode root = transport.postJson(Capability.CHAT, "/v1/echo", Map.of());
        assertEquals(7, root.path("value").asInt());
        assertEquals(2, stub.requests().size());
    }

    @Test
    void asrMultipartUploadIsRetriedAfterServerError() {
        stub.on("/v1/asr", UNAVAILABLE, Reply.json(200, "{\"text\":\"hi\",\"base_resp\":{\"status_code\":0}}"));
        JsonNode root = upload(Capability.ASR, "/v1/asr");
        assertEquals("hi", root.path("text").asText());
        assertEquals(2, stub.requests().size());
        StubServer.Request first = stub.requests().get(0);
        assertTrue(first.header("Content-Type").startsWith("multipart/form-data; boundary=kgf-"));
        assertEquals("zh", first.header("language"));
    }

    @Test
    void multipartUploadForCreationCapabilityIsNotRetriedAfterServerError() {
        stub.on("/v1/asr", UNAVAILABLE, Reply.json(200, "{\"text\":\"hi\",\"base_resp\":{\"status_code\":0}}"));
        assertThrows(AiApiException.class, () -> upload(Capability.VIDEO, "/v1/asr"));
        assertEquals(1, stub.requests().size());
    }

    private JsonNode upload(Capability capability, String path) {
        return transport.postMultipart(capability, path, Map.of("model", "m"), "file", "a.wav", "audio/wav",
            new byte[]{1, 2, 3}, Map.of("language", "zh"));
    }
}
