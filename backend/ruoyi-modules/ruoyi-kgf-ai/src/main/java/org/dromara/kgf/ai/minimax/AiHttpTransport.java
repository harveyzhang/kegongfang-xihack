package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通用 JSON 接口传输层：按能力选 Key 做 Bearer 鉴权、JSON 与 multipart 请求、
 * base_resp 与「HTTP 状态码 + error」两类错误归一、可重试错误的有限重试，以及结果文件下载。
 * 每个供应方一个子类（MiniMaxTransport；M1 Task 4 的 OpenAiNextTransport）。
 */
public class AiHttpTransport {

    private static final Set<String> RETRYABLE_CODES = Set.of("1000", "1001", "1002", "1024", "1033");
    private static final Pattern TRAILING_CODE = Pattern.compile("\\((\\d{4,5})\\)\\s*$");

    private final ApiEndpoint props;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final HttpClient httpOnce;

    public AiHttpTransport(ApiEndpoint props, ObjectMapper mapper) {
        this(props, mapper, HttpClient.Redirect.NORMAL);
    }

    protected AiHttpTransport(ApiEndpoint props, ObjectMapper mapper, HttpClient.Redirect redirects) {
        this.props = props;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(props.getConnectTimeoutSeconds()))
            .followRedirects(redirects)
            .build();
        this.httpOnce = redirects == HttpClient.Redirect.NEVER ? http : HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(props.getConnectTimeoutSeconds()))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    }

    public JsonNode postJson(Capability capability, String path, Object body) {
        String json = toJson(body);
        return withRetry(retriesAmbiguousFailures(capability), () -> sendOnce(capability, path, "application/json",
            HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8), Map.of()));
    }

    /** 非幂等生成使用单次提交；不自动重试或跟随重定向转发请求体及鉴权。 */
    protected JsonNode postJsonOnce(Capability capability, String path, Object body) {
        return sendOnce(httpOnce, capability, path, "application/json",
            HttpRequest.BodyPublishers.ofString(toJson(body), StandardCharsets.UTF_8), Map.of());
    }

    public JsonNode getJson(Capability capability, String path) {
        return withRetry(true, () -> sendOnce(capability, path, null, null, Map.of()));
    }

    /**
     * multipart/form-data 上传（语音识别）；headers 为额外请求头（如 language）。
     */
    public JsonNode postMultipart(Capability capability, String path, Map<String, String> fields, String fileField,
                                  String fileName, String fileMime, byte[] file, Map<String, String> headers) {
        String boundary = "kgf-" + UUID.randomUUID();
        byte[] payload = multipart(boundary, fields, fileField, fileName, fileMime, file);
        return withRetry(retriesAmbiguousFailures(capability), () -> sendOnce(capability, path,
            "multipart/form-data; boundary=" + boundary, HttpRequest.BodyPublishers.ofByteArray(payload), headers));
    }

    /** 非幂等文件创建只提交一次；超时等结果不明的失败由业务层核对，不自动重传。 */
    protected JsonNode postMultipartOnce(Capability capability, String path, Map<String, String> fields, String fileField,
                                        String fileName, String fileMime, byte[] file, Map<String, String> headers) {
        String boundary = "kgf-" + UUID.randomUUID();
        byte[] payload = multipart(boundary, fields, fileField, fileName, fileMime, file);
        return sendOnce(httpOnce, capability, path, "multipart/form-data; boundary=" + boundary,
            HttpRequest.BodyPublishers.ofByteArray(payload), headers);
    }

    /**
     * 下载供应方返回的文件地址（字幕、成片等）；这些地址自带签名，不发送鉴权头。
     * 下载是幂等的 GET：超时、网络错误、5xx 与 429 按配置重试；整个交换（含读取响应体）受 downloadTimeoutSeconds 总时限约束，
     * 响应体超过 maxDownloadBytes 立即中止并报 TOO_LARGE，不会把超大文件读进内存。
     */
    public byte[] download(String url) {
        return downloadBytes(url, props.getMaxDownloadBytes());
    }

    /** 下载 JSON（如字幕文件）；上限用 maxJsonDownloadBytes，比成片小得多。 */
    public JsonNode downloadJson(String url) {
        byte[] bytes = downloadBytes(url, props.getMaxJsonDownloadBytes());
        try {
            return mapper.readTree(bytes);
        } catch (IOException e) {
            throw new AiApiException("BAD_RESPONSE", 200, "下载内容不是 JSON", null, false);
        }
    }

    private byte[] downloadBytes(String url, long maxBytes) {
        return withRetry(true, () -> downloadOnce(url, maxBytes));
    }

    private byte[] downloadOnce(String url, long maxBytes) {
        int deadline = props.getDownloadTimeoutSeconds();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(deadline))
            .GET()
            .build();
        HttpResponse<byte[]> response = execute(request, new LimitedBody(maxBytes), deadline);
        int status = response.statusCode();
        if (status / 100 != 2) {
            throw new AiApiException("DOWNLOAD_" + status, status, "文件下载失败", null, status == 429 || status >= 500);
        }
        return response.body();
    }

    static byte[] multipart(String boundary, Map<String, String> fields, String fileField, String fileName,
                            String fileMime, byte[] file) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        fields.forEach((name, value) -> writeUtf8(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\""
            + name + "\"\r\n\r\n" + value + "\r\n"));
        writeUtf8(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + fileField + "\"; filename=\""
            + fileName + "\"\r\nContent-Type: " + fileMime + "\r\n\r\n");
        out.writeBytes(file);
        writeUtf8(out, "\r\n--" + boundary + "--\r\n");
        return out.toByteArray();
    }

    private static void writeUtf8(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 创建并计费的调用（视频、音乐的 POST）不能重发「可能已被受理」的失败，否则会产生重复的付费任务；
     * 查询与其余能力重发是安全的。
     */
    private static boolean retriesAmbiguousFailures(Capability capability) {
        return capability != Capability.VIDEO && capability != Capability.MUSIC;
    }

    private <T> T withRetry(boolean retryAmbiguous, Supplier<T> once) {
        int attempt = 0;
        while (true) {
            try {
                return once.get();
            } catch (AiApiException e) {
                if (!shouldRetry(e, retryAmbiguous) || attempt >= props.getMaxRetries()) {
                    throw e;
                }
                attempt++;
                sleep(props.getRetryBackoffMillis() * attempt);
            }
        }
    }

    /**
     * 超时、网络错误、5xx 与 1000/1001/1024/1033 说明不了对方有没有受理请求（歧义）；
     * 只有 HTTP 429 与 1002（限流）明确是未受理。retryAmbiguous 为 false 时只重试后者。
     */
    private static boolean shouldRetry(AiApiException e, boolean retryAmbiguous) {
        return e.isRetryable() && (retryAmbiguous || e.getHttpStatus() == 429 || "1002".equals(e.getCode()));
    }

    /**
     * 取该能力的 Key 并校验：去掉首尾空白（环境变量常带换行），其余只允许可见 ASCII。
     * 非法 Key 若直接进请求头，java.net.http 抛出的异常消息会带出整个 Key，并随失败记录落库，
     * 所以在这里拦下，消息只写能力名。
     */
    private String requireApiKey(Capability capability) {
        String apiKey = props.keyFor(capability);
        if (apiKey == null || apiKey.isBlank()) {
            throw new AiApiException("NO_API_KEY", 0,
                "未配置 API Key（" + capability.key() + "，" + props.getBaseUrl() + "）", null, false);
        }
        apiKey = apiKey.strip();
        for (int i = 0; i < apiKey.length(); i++) {
            char c = apiKey.charAt(i);
            if (c < 0x21 || c > 0x7e) {
                throw new AiApiException("BAD_API_KEY", 0,
                    "API Key 含空白或非 ASCII 字符（" + capability.key() + "），请检查环境变量", null, false);
            }
        }
        return apiKey;
    }

    private JsonNode sendOnce(Capability capability, String path, String contentType,
                              HttpRequest.BodyPublisher body, Map<String, String> headers) {
        return sendOnce(http, capability, path, contentType, body, headers);
    }

    private JsonNode sendOnce(HttpClient client, Capability capability, String path, String contentType,
                              HttpRequest.BodyPublisher body, Map<String, String> headers) {
        String apiKey = requireApiKey(capability);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(props.getBaseUrl() + path))
            .timeout(Duration.ofSeconds(props.getRequestTimeoutSeconds()))
            .header("Authorization", "Bearer " + apiKey);
        headers.forEach(builder::header);
        if (body == null) {
            builder.GET();
        } else {
            builder.header("Content-Type", contentType).POST(body);
        }
        int deadline = props.getRequestTimeoutSeconds();
        HttpResponse<byte[]> response = execute(client, builder.build(), new LimitedBody(props.getMaxResponseBytes()), deadline);
        JsonNode root = parse(response.statusCode(), new String(response.body(), StandardCharsets.UTF_8));
        String traceId = root.hasNonNull("trace_id")
            ? root.get("trace_id").asText()
            : response.headers().firstValue("Trace-Id").orElse(null);
        int status = response.statusCode();
        if (status / 100 != 2) {
            String message = root.path("error").path("message")
                .asText(root.path("base_resp").path("status_msg").asText("HTTP " + status));
            Matcher matcher = TRAILING_CODE.matcher(message);
            String code = matcher.find() ? matcher.group(1) : String.valueOf(status);
            boolean retryable = status == 429 || status >= 500 || RETRYABLE_CODES.contains(code);
            throw new AiApiException(code, status, message, traceId, retryable);
        }
        long statusCode = root.path("base_resp").path("status_code").asLong(0);
        if (statusCode != 0) {
            String code = String.valueOf(statusCode);
            throw new AiApiException(code, status, root.path("base_resp").path("status_msg").asText(""),
                traceId, RETRYABLE_CODES.contains(code));
        }
        return root;
    }

    /**
     * 发送并等待完整响应（含响应体），总时限 deadlineSeconds。HttpRequest.timeout 只管到响应头；
     * 响应体停住不动时只有这里的总时限能兜住，超时后取消交换（JDK 会中止连接）。
     */
    private <T> HttpResponse<T> execute(HttpRequest request, HttpResponse.BodyHandler<T> handler, int deadlineSeconds) {
        return execute(http, request, handler, deadlineSeconds);
    }

    private <T> HttpResponse<T> execute(HttpClient client, HttpRequest request,
                                      HttpResponse.BodyHandler<T> handler, int deadlineSeconds) {
        CompletableFuture<HttpResponse<T>> future = client.sendAsync(request, handler);
        try {
            return future.get(deadlineSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new AiApiException("TIMEOUT", 0, "请求超时 " + request.uri().getPath(), null, true);
        } catch (ExecutionException e) {
            throw translate(e.getCause(), request);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiApiException("INTERRUPTED", 0, "请求被中断", null, false);
        }
    }

    private static AiApiException translate(Throwable cause, HttpRequest request) {
        Throwable root = cause;
        while ((root instanceof CompletionException || root instanceof ExecutionException) && root.getCause() != null) {
            root = root.getCause();
        }
        if (root instanceof AiApiException api) {
            return api;
        }
        if (root instanceof HttpTimeoutException) {
            return new AiApiException("TIMEOUT", 0, "请求超时 " + request.uri().getPath(), null, true);
        }
        return new AiApiException("IO", 0, "网络错误 " + (root == null ? "" : root.getMessage()), null, true);
    }

    /** 带上限的响应体：累计字节超过 maxBytes（或 Content-Length 已超）就取消订阅并以 TOO_LARGE 失败。 */
    static final class LimitedBody implements HttpResponse.BodyHandler<byte[]> {

        private final long maxBytes;

        LimitedBody(long maxBytes) {
            this.maxBytes = maxBytes;
        }

        @Override
        public HttpResponse.BodySubscriber<byte[]> apply(HttpResponse.ResponseInfo info) {
            long declared = info.headers().firstValueAsLong("Content-Length").orElse(-1);
            return new LimitedSubscriber(maxBytes, declared > maxBytes);
        }
    }

    private static final class LimitedSubscriber implements HttpResponse.BodySubscriber<byte[]> {

        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private final long maxBytes;
        private final boolean declaredTooLarge;
        private Flow.Subscription subscription;
        private long received;

        LimitedSubscriber(long maxBytes, boolean declaredTooLarge) {
            this.maxBytes = maxBytes;
            this.declaredTooLarge = declaredTooLarge;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            if (declaredTooLarge) {
                subscription.cancel();
                result.completeExceptionally(tooLarge());
                return;
            }
            subscription.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (result.isDone()) {
                return;
            }
            for (ByteBuffer item : items) {
                received += item.remaining();
                if (received > maxBytes) {
                    subscription.cancel();
                    result.completeExceptionally(tooLarge());
                    return;
                }
                byte[] chunk = new byte[item.remaining()];
                item.get(chunk);
                buffer.writeBytes(chunk);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            result.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            result.complete(buffer.toByteArray());
        }

        private AiApiException tooLarge() {
            return new AiApiException("TOO_LARGE", 0, "响应体超过上限 " + maxBytes + " 字节", null, false);
        }
    }

    private JsonNode parse(int status, String text) {
        try {
            return mapper.readTree(text);
        } catch (JsonProcessingException e) {
            String body = text == null ? "" : text;
            String head = body.length() > 200 ? body.substring(0, 200) : body;
            throw new AiApiException("BAD_RESPONSE", status, "响应不是 JSON：" + head, null,
                status >= 500 || status == 429);
        }
    }

    private String toJson(Object body) {
        try {
            return mapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("请求体无法序列化", e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiApiException("INTERRUPTED", 0, "重试等待被中断", null, false);
        }
    }
}
