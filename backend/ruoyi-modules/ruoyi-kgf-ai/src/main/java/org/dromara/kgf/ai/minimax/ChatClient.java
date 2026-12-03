package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * MiniMax 对话（OpenAI 兼容 Chat Completions）。
 * M3 用 thinking.type 开关思考；M3.1 系列强制思考，改用 reasoning_effort（计划2裁定 P2-R5）。
 */
@Component
@RequiredArgsConstructor
public class ChatClient {

    static final String PATH = "/v1/chat/completions";
    private static final String FORCED_THINKING_PREFIX = "MiniMax-M3.1";
    private static final Pattern THINK = Pattern.compile("(?s)<think>.*?</think>");

    private final MiniMaxTransport transport;
    private final MiniMaxProperties props;
    private final AiCallRunner runner;

    public ChatResult chat(AiCallMeta meta, ChatRequest request) {
        String model = props.getChatModel();
        int inputChars = request.messages().stream()
            .map(ChatMessage::content)
            .mapToInt(content -> content == null ? 0 : content.length())
            .sum();
        return runner.run(meta.context(model, inputChars), () -> call(model, request),
            result -> new RunMetrics(result.content(), result.promptTokens(), result.completionTokens(),
                AiCost.chat(props.getPricing(), result.promptTokens(), result.completionTokens())));
    }

    private ChatResult call(String model, ChatRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", request.messages());
        if (model.startsWith(FORCED_THINKING_PREFIX)) {
            body.put("reasoning_effort", request.thinking() ? "high" : "low");
        } else {
            body.put("thinking", Map.of("type", request.thinking() ? "adaptive" : "disabled"));
        }
        body.put("reasoning_split", true);
        body.put("max_completion_tokens", request.maxCompletionTokens() != null
            ? request.maxCompletionTokens() : props.getChatMaxCompletionTokens());
        if (request.temperature() != null) {
            body.put("temperature", request.temperature());
        }
        JsonNode root = transport.postJson(Capability.CHAT, PATH, body);
        JsonNode choice = root.path("choices").path(0);
        JsonNode message = choice.path("message");
        String content = THINK.matcher(message.path("content").asText("")).replaceAll("").trim();
        String reasoning = message.hasNonNull("reasoning_content") ? message.get("reasoning_content").asText() : null;
        JsonNode usage = root.path("usage");
        boolean sensitive = root.path("input_sensitive").asBoolean(false) || root.path("output_sensitive").asBoolean(false);
        return new ChatResult(content, reasoning, choice.path("finish_reason").asText(""),
            usage.path("prompt_tokens").asInt(0), usage.path("completion_tokens").asInt(0), sensitive);
    }
}
