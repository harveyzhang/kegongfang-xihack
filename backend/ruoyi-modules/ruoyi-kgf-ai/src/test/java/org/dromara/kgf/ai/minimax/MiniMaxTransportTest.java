package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class MiniMaxTransportTest extends ClientTestSupport {

    @Test
    void postsJsonWithBearerKey() {
        stub.on("/v1/echo", Reply.json(200, "{\"ok\":true,\"base_resp\":{\"status_code\":0,\"status_msg\":\"success\"}}"));
        JsonNode root = transport.postJson(Capability.CHAT, "/v1/echo", Map.of("model", "m"));
        assertTrue(root.path("ok").asBoolean());
        StubServer.Request request = stub.requests().get(0);
        assertEquals("POST", request.method());
        assertEquals("Bearer test-key", request.authorization());
        assertEquals("application/json", request.header("Content-Type"));
        assertEquals("{\"model\":\"m\"}", request.body());
    }

    @Test
    void capabilityKeyOverridesDefaultKey() {
        props.getApiKeys().put("music", "mplan-key");
        props.getApiKeys().put("video", " ");
        stub.on("/v1/echo", Reply.json(200, "{\"base_resp\":{\"status_code\":0}}"));
        transport.postJson(Capability.MUSIC, "/v1/echo", Map.of());
        transport.postJson(Capability.VIDEO, "/v1/echo", Map.of());
        assertEquals("Bearer mplan-key", stub.requests().get(0).authorization());
        assertEquals("Bearer test-key", stub.requests().get(1).authorization());
    }

    @Test
    void speechOverrideRoutesCloneLifecycleCatalogAndBothKindsOfTtsThroughTheSameKey() {
        String success = "\"base_resp\":{\"status_code\":0}";
        stub.on("/v1/files/upload", Reply.json(200, "{\"file\":{\"file_id\":42,\"purpose\":\"voice_clone\"}," + success + "}"));
        stub.on("/v1/voice_clone", Reply.json(200, "{" + success + "}"));
        stub.on("/v1/get_voice", Reply.json(200, "{\"voice_cloning\":[{\"voice_id\":\"KgfVoice001\"}]," + success + "}"));
        stub.on("/v1/delete_voice", Reply.json(200, "{\"voice_id\":\"KgfVoice001\"," + success + "}"));
        stub.on("/v1/files/delete", Reply.json(200, "{\"file_id\":42," + success + "}"));
        stub.on(SpeechClient.PATH, Reply.json(200, "{\"data\":{\"audio\":\"00\"}," + success + "}"));
        stub.on("/v1/echo", Reply.json(200, "{" + success + "}"));
        VoiceCloneClient clone = new VoiceCloneClient(transport);
        clone.cloneVoice(42, "KgfVoice001");
        assertEquals("Bearer test-key", stub.requests().getFirst().authorization());
        props.getApiKeys().put("speech", "speech-fixture");
        clone.uploadCloneAudio(new byte[]{1}, "audio/wav");
        clone.cloneVoice(42, "KgfVoice001");
        new VoiceCatalogClient(transport).list();
        assertTrue(clone.isListedClonedVoice("KgfVoice001"));
        SpeechClient speech = new SpeechClient(transport, props, runner);
        speech.synthesize(AiCallMeta.scene("test.system"), SpeechRequest.of("测试", "zh"));
        speech.synthesize(AiCallMeta.scene("test.personal"), new SpeechRequest("测试", "zh", "KgfVoice001", null));
        clone.deleteClonedVoice("KgfVoice001");
        clone.deleteCloneFile(42);
        transport.postJson(Capability.CHAT, "/v1/echo", Map.of());
        transport.postJson(Capability.ASR, "/v1/echo", Map.of());
        assertEquals(11, stub.requests().size());
        stub.requests().subList(1, 9).forEach(request -> assertEquals("Bearer speech-fixture", request.authorization()));
        assertEquals("Bearer test-key", stub.requests().get(9).authorization());
        assertEquals("Bearer test-key", stub.requests().get(10).authorization());
    }

    @Test
    void baseRespErrorBecomesExceptionWithTraceId() {
        stub.on("/v1/echo", Reply.json(200, "{\"base_resp\":{\"status_code\":1008,\"status_msg\":\"insufficient balance\"}}"));
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.postJson(Capability.CHAT, "/v1/echo", Map.of()));
        assertEquals("1008", e.getCode());
        assertFalse(e.isRetryable());
        assertEquals("trace-test", e.getTraceId());
        assertTrue(e.getMessage().contains("insufficient balance"));
        assertEquals(1, stub.requests().size());
    }

    @Test
    void retriesRateLimitOnceThenSucceeds() {
        stub.on("/v1/echo",
            Reply.json(200, "{\"base_resp\":{\"status_code\":1002,\"status_msg\":\"rate limit\"}}"),
            Reply.json(200, "{\"value\":7,\"base_resp\":{\"status_code\":0}}"));
        JsonNode root = transport.postJson(Capability.CHAT, "/v1/echo", Map.of());
        assertEquals(7, root.path("value").asInt());
        assertEquals(2, stub.requests().size());
    }

    @Test
    void v2HttpErrorUsesTrailingCodeFromMessage() {
        stub.on("/v2/query/video_generation/t1", Reply.json(401,
            "{\"type\":\"error\",\"error\":{\"type\":\"authorized_error\",\"message\":\"invalid api key (1004)\",\"http_code\":\"401\"},\"request_id\":\"r1\"}"));
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.getJson(Capability.VIDEO, "/v2/query/video_generation/t1"));
        assertEquals("1004", e.getCode());
        assertEquals(401, e.getHttpStatus());
        assertFalse(e.isRetryable());
        assertEquals("GET", stub.requests().get(0).method());
    }

    @Test
    void missingApiKeyFailsWithoutCalling() {
        props.setApiKey(" ");
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.postJson(Capability.CHAT, "/v1/echo", Map.of()));
        assertEquals("NO_API_KEY", e.getCode());
        assertTrue(stub.requests().isEmpty());
    }

    @Test
    void downloadsBytesAndJsonWithoutAuthorization() {
        stub.on("/files/a.bin", Reply.bytes(new byte[]{1, 2, 3}, "application/octet-stream"));
        stub.on("/files/a.json", Reply.json(200, "[{\"text\":\"x\"}]"));
        assertArrayEquals(new byte[]{1, 2, 3}, transport.download(stub.baseUrl() + "/files/a.bin"));
        assertEquals("x", transport.downloadJson(stub.baseUrl() + "/files/a.json").path(0).path("text").asText());
        assertNull(stub.requests().get(0).authorization());
    }

    @Test
    void apiKeyWhitespaceIsStrippedBeforeSending() {
        stub.on("/v1/echo", Reply.json(200, "{\"base_resp\":{\"status_code\":0}}"));
        props.setApiKey("test-key\n");
        transport.postJson(Capability.CHAT, "/v1/echo", Map.of());
        props.setApiKey(" \ttest-key\r\n");
        transport.postJson(Capability.CHAT, "/v1/echo", Map.of());
        assertEquals("Bearer test-key", stub.requests().get(0).authorization());
        assertEquals("Bearer test-key", stub.requests().get(1).authorization());
    }

    @Test
    void apiKeyWithZeroWidthSpaceIsRejectedWithoutLeakingIt() {
        props.setApiKey("SECRETKEY123\u200BTAIL456");
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.postJson(Capability.CHAT, "/v1/echo", Map.of()));
        assertEquals("BAD_API_KEY", e.getCode());
        assertFalse(e.isRetryable());
        // 消息里只能出现能力名，不能出现 Key 的任何片段
        assertEquals("AI 接口调用失败 [BAD_API_KEY] API Key 含空白或非 ASCII 字符（chat），请检查环境变量", e.getMessage());
        assertTrue(stub.requests().isEmpty());
    }

    @Test
    void apiKeyWithEmbeddedLineBreakIsRejectedWithoutLeakingIt() {
        props.getApiKeys().put("video", "SECRETKEY123\r\nX-Injected: 1");
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.getJson(Capability.VIDEO, "/v1/echo"));
        assertEquals("BAD_API_KEY", e.getCode());
        assertEquals("AI 接口调用失败 [BAD_API_KEY] API Key 含空白或非 ASCII 字符（video），请检查环境变量", e.getMessage());
        assertTrue(stub.requests().isEmpty());
    }

    @Test
    void missingApiKeyMessageNamesCapabilityAndEndpointNotProvider() {
        props.setApiKey("");
        AiApiException e = assertThrows(AiApiException.class,
            () -> transport.postJson(Capability.IMAGE, "/v1/echo", Map.of()));
        assertEquals("AI 接口调用失败 [NO_API_KEY] 未配置 API Key（image，" + stub.baseUrl() + "）", e.getMessage());
    }

    @Test
    void springWiringKeepsBigDecimalAsNumberDespiteSharedMapper() {
        // 应用共享的 ObjectMapper 把 BigDecimal 序列化成字符串（ruoyi-common-json 的 JacksonConfig）；传输层须自带普通 mapper
        ObjectMapper shared = new ObjectMapper()
            .registerModule(new SimpleModule().addSerializer(BigDecimal.class, ToStringSerializer.instance));
        stub.on("/v1/echo", Reply.json(200, "{\"base_resp\":{\"status_code\":0}}"));
        try (AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext()) {
            spring.registerBean(MiniMaxProperties.class, () -> props);
            spring.registerBean(ObjectMapper.class, () -> shared);
            spring.register(MiniMaxTransport.class);
            spring.refresh();
            spring.getBean(MiniMaxTransport.class)
                .postJson(Capability.CHAT, "/v1/echo", Map.of("price", new BigDecimal("1.50")));
        }
        assertEquals("{\"price\":1.50}", stub.requests().get(0).body());
    }

    @Test
    void multipartPayloadHasExpectedByteLayout() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("model", "asr-1.0");
        fields.put("note", "转写");
        byte[] file = {0, 1, (byte) 0xff, '\r', '\n'};
        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        expected.writeBytes(("--B\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\nasr-1.0\r\n"
            + "--B\r\nContent-Disposition: form-data; name=\"note\"\r\n\r\n转写\r\n"
            + "--B\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
        expected.writeBytes(file);
        expected.writeBytes("\r\n--B--\r\n".getBytes(StandardCharsets.UTF_8));
        assertArrayEquals(expected.toByteArray(),
            AiHttpTransport.multipart("B", fields, "file", "a.wav", "audio/wav", file));
    }
}
