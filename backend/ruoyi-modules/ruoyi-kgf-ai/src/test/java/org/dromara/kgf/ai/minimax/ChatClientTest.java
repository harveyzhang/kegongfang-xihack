package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@Tag("dev")
class ChatClientTest extends ClientTestSupport {

    private ChatClient client;

    @BeforeEach
    void createClient() {
        client = new ChatClient(transport, props, runner);
    }

    @Test
    void sendsM3RequestWithThinkingDisabledAndParsesReply() throws IOException {
        stub.on(ChatClient.PATH, Reply.json(200, """
            {"id":"c1","choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant",
             "content":"<think>x</think>{\\"title\\":\\"门店安全\\"}"}}],
             "usage":{"prompt_tokens":120,"completion_tokens":30,"total_tokens":150},
             "input_sensitive":false,"output_sensitive":false,"base_resp":{"status_code":0,"status_msg":""}}
            """));
        ChatResult result = client.chat(AiCallMeta.scene("test.chat"),
            ChatRequest.of(ChatMessage.system("只输出 JSON"), ChatMessage.user("生成标题")));
        assertEquals("{\"title\":\"门店安全\"}", result.content());
        assertEquals("stop", result.finishReason());
        assertEquals(120, result.promptTokens());
        assertEquals(30, result.completionTokens());
        assertFalse(result.sensitive());
        assertFalse(result.truncated());

        JsonNode sent = sentBody(0);
        assertEquals("MiniMax-M3", sent.path("model").asText());
        assertEquals("disabled", sent.path("thinking").path("type").asText());
        assertTrue(sent.path("reasoning_effort").isMissingNode());
        assertTrue(sent.path("reasoning_split").asBoolean());
        assertEquals(16384, sent.path("max_completion_tokens").asInt());
        assertTrue(sent.path("temperature").isMissingNode());
        assertEquals("system", sent.path("messages").path(0).path("role").asText());
        assertEquals("生成标题", sent.path("messages").path(1).path("content").asText());
        verify(recorder).success(
            argThat(c -> "test.chat".equals(c.scene()) && "MiniMax-M3".equals(c.model()) && c.inputChars() == 12),
            eq("{\"title\":\"门店安全\"}"), anyLong(), eq(120), eq(30), eq(new BigDecimal("0.0005")));
    }

    @Test
    void flashPreviewModelUsesReasoningEffortInsteadOfDisabledThinking() throws IOException {
        props.setChatModel("MiniMax-M3.1-Flash-Preview");
        stub.on(ChatClient.PATH, Reply.json(200,
            "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"ok\"}}],"
                + "\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1},\"base_resp\":{\"status_code\":0}}"));
        client.chat(AiCallMeta.scene("test.chat"), ChatRequest.of(ChatMessage.user("hi")));
        JsonNode sent = sentBody(0);
        assertTrue(sent.path("thinking").isMissingNode());
        assertEquals("low", sent.path("reasoning_effort").asText());
    }

    @Test
    void rejectionIsRecordedAsFailure() {
        stub.on(ChatClient.PATH, Reply.json(200, "{\"base_resp\":{\"status_code\":1004,\"status_msg\":\"login fail\"}}"));
        AiApiException e = assertThrows(AiApiException.class,
            () -> client.chat(AiCallMeta.scene("test.chat"), ChatRequest.of(ChatMessage.user("hi"))));
        assertEquals("1004", e.getCode());
        verify(recorder).failure(any(), anyLong(), contains("1004"));
    }
}
