package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.RunMetrics;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** 真正的 Chat Completions SSE；单次请求，不重发已开始计费或已输出的回答。 */
@Component
@RequiredArgsConstructor
public class MiniMaxStreamingClient {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_STREAM_BYTES = 512 * 1024;
    private static final int MAX_EVENT_BYTES = 64 * 1024;
    private final MiniMaxProperties props;
    private final AiCallRunner runner;

    public ChatResult stream(AiCallMeta meta, ChatRequest request, Consumer<String> output, BooleanSupplier cancelled) {
        int chars = request.messages().stream().mapToInt(message -> message.content().length()).sum();
        return runner.run(meta.context(props.getChatModel(), chars), () -> exchange(request, output, cancelled),
            result -> new RunMetrics("streamed chars=" + result.content().length(), result.promptTokens(), result.completionTokens(),
                AiCost.chat(props.getPricing(), result.promptTokens(), result.completionTokens())));
    }

    ChatResult exchange(ChatRequest request, Consumer<String> output, BooleanSupplier cancelled) {
        String key = props.keyFor(Capability.CHAT);
        if (key == null || key.isBlank()) throw failure("NO_API_KEY", "问答服务尚未配置");
        key = key.strip();
        if (!key.chars().allMatch(value -> value >= 0x21 && value <= 0x7e)) throw failure("BAD_API_KEY", "问答服务配置无效");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.getChatModel());
        body.put("messages", request.messages());
        body.put("stream", true);
        body.put("stream_options", Map.of("include_usage", true));
        body.put("reasoning_split", true);
        if (props.getChatModel().startsWith("MiniMax-M3.1")) body.put("reasoning_effort", "low");
        else body.put("thinking", Map.of("type", "disabled"));
        body.put("max_completion_tokens", request.maxCompletionTokens() == null ? 1024 : request.maxCompletionTokens());
        int timeout = Math.max(1, Math.min(60, props.getRequestTimeoutSeconds()));
        AtomicReference<InputStream> input = new AtomicReference<>();
        AtomicBoolean expired = new AtomicBoolean();
        long deadline = System.nanoTime() + Duration.ofSeconds(timeout).toNanos();
        // 独立连接明确禁止重定向，Bearer 不会随跨域跳转泄漏。
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(Math.max(1, Math.min(10, props.getConnectTimeoutSeconds()))))
            .followRedirects(HttpClient.Redirect.NEVER).build();
             var timer = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().factory())) {
            var httpRequest = HttpRequest.newBuilder(URI.create(props.getBaseUrl() + ChatClient.PATH))
                .timeout(Duration.ofSeconds(timeout)).header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json").header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build();
            var future = http.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            var guard = timer.scheduleAtFixedRate(() -> {
                if (cancelled.getAsBoolean() || System.nanoTime() > deadline) {
                    expired.set(true);
                    future.cancel(true);
                    close(input.get());
                }
            }, 0, 100, TimeUnit.MILLISECONDS);
            try {
                var response = future.get(timeout, TimeUnit.SECONDS);
                input.set(response.body());
                try (var stream = response.body()) {
                    if (expired.get() || cancelled.getAsBoolean()) throw failure("CANCELLED", "回答已停止");
                    if (response.statusCode() / 100 != 2) throw failure("HTTP_" + response.statusCode(), "问答供应商请求失败，请稍后重试");
                    if (!response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream")) {
                        throw failure("BAD_RESPONSE", "问答供应商未返回流式响应");
                    }
                    return read(stream, output, cancelled);
                }
            } finally { guard.cancel(true); close(input.get()); }
        } catch (AiApiException e) { throw e; }
        catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw failure(expired.get() ? "TIMEOUT" : "STREAM_FAILED", cancelled.getAsBoolean() ? "回答已停止" : "回答中断，已接收的文字保留");
        }
    }

    static ChatResult read(InputStream input, Consumer<String> output, BooleanSupplier cancelled) throws Exception {
        var line = new ByteArrayOutputStream();
        var event = new StringBuilder();
        var answer = new StringBuilder();
        var filter = new VisibleText();
        int received = 0;
        int promptTokens = 0;
        int completionTokens = 0;
        String finish = "";
        boolean done = false;
        while (!done) {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw failure("CANCELLED", "回答已停止");
            int value = input.read();
            if (value < 0) break;
            if (++received > MAX_STREAM_BYTES || line.size() > MAX_EVENT_BYTES || event.length() > MAX_EVENT_BYTES) throw failure("TOO_LARGE", "问答响应超过限制");
            if (value != '\n') { line.write(value); continue; }
            String text = line.toString(StandardCharsets.UTF_8).replaceFirst("\r$", "");
            line.reset();
            if (text.startsWith("data:")) { event.append(text.substring(5).stripLeading()); continue; }
            if (!text.isEmpty() || event.isEmpty()) continue;
            String payload = event.toString();
            event.setLength(0);
            if ("[DONE]".equals(payload)) { done = true; break; }
            JsonNode root = JSON.readTree(payload);
            if (root.hasNonNull("error") || root.path("base_resp").path("status_code").asInt() != 0) throw failure("UPSTREAM_ERROR", "问答供应商中断了回答");
            if (root.path("input_sensitive").asBoolean() || root.path("output_sensitive").asBoolean()) throw failure("CONTENT_BLOCKED", "此问题无法继续回答");
            JsonNode usage = root.path("usage");
            if (usage.has("prompt_tokens")) promptTokens = usage.path("prompt_tokens").asInt();
            if (usage.has("completion_tokens")) completionTokens = usage.path("completion_tokens").asInt();
            JsonNode choice = root.path("choices").path(0);
            if (choice.hasNonNull("finish_reason")) finish = choice.path("finish_reason").asText();
            String visible = filter.accept(choice.path("delta").path("content").asText(""), false);
            if (!visible.isEmpty()) {
                if (answer.length() + visible.length() > 2000) {
                    String last = visible.substring(0, 2000 - answer.length());
                    if (!last.isEmpty()) { answer.append(last); output.accept(last); }
                    finish = "length"; done = true; break;
                }
                answer.append(visible);
                output.accept(visible);
            }
        }
        if (!done && finish.isEmpty()) throw failure("INCOMPLETE", "回答中断，已接收的文字保留");
        String tail = filter.accept("", true);
        if (!tail.isEmpty() && answer.length() < 2000) { tail = tail.substring(0, Math.min(tail.length(), 2000 - answer.length())); answer.append(tail); output.accept(tail); }
        if (answer.toString().isBlank()) throw failure("EMPTY_ANSWER", "未返回可展示的回答，请缩短问题后重试");
        return new ChatResult(answer.toString(), null, finish, promptTokens, completionTokens, false);
    }

    /** 跨 SSE 分片过滤推理标签与内部 [P123] 引用，不把未闭合片段送到浏览器。 */
    static final class VisibleText {
        private final StringBuilder pending = new StringBuilder();
        private boolean thinking;
        String accept(String chunk, boolean end) {
            pending.append(chunk);
            var result = new StringBuilder();
            while (!pending.isEmpty()) {
                String value = pending.toString();
                String marker = thinking ? "</think>" : "<think>";
                if (thinking && !value.startsWith(marker)) {
                    int close = value.indexOf(marker);
                    if (close > 0) { pending.delete(0, close); continue; }
                    if (close < 0) {
                        int keep = 0;
                        if (!end) for (int size = 1; size < marker.length() && size <= value.length(); size++) {
                            if (value.endsWith(marker.substring(0, size))) keep = size;
                        }
                        pending.delete(0, pending.length() - keep); break;
                    }
                }
                if (value.startsWith(marker)) { thinking = !thinking; pending.delete(0, marker.length()); continue; }
                if (marker.startsWith(value) && !end) break;
                if (!thinking && value.startsWith("[P")) {
                    int close = value.indexOf(']');
                    if (close < 0 && value.length() < 32 && !end) break;
                    if (close >= 0 && value.substring(0, close + 1).matches("\\[P\\d+\\]")) { pending.delete(0, close + 1); continue; }
                }
                if (!thinking && value.equals("[") && !end) break;
                if (!thinking) result.append(pending.charAt(0));
                pending.deleteCharAt(0);
            }
            return result.toString();
        }
    }

    private static AiApiException failure(String code, String message) { return new AiApiException(code, 0, message, null, false); }
    private static void close(InputStream stream) { if (stream != null) try { stream.close(); } catch (Exception ignored) { } }
}
