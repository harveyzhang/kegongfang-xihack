package org.dromara.kgf.ai.openainext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.AiHttpTransport;
import org.dromara.kgf.ai.minimax.Capability;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.Locale;

@Component
public class OpenAiNextTransport extends AiHttpTransport {
    private final OpenAiNextProperties properties;
    @Autowired
    public OpenAiNextTransport(OpenAiNextProperties properties) { this(properties, new ObjectMapper()); }
    public OpenAiNextTransport(OpenAiNextProperties properties, ObjectMapper mapper) {
        super(properties, mapper, HttpClient.Redirect.NEVER);
        this.properties = properties;
    }

    /** 图像和视频生成均不重试，包括无法确认是否已受理的网络失败。 */
    @Override public JsonNode postJson(Capability capability, String path, Object body) {
        try { return postJsonOnce(capability, path, body); }
        catch (AiApiException error) { throw sanitized(error); }
    }

    @Override public JsonNode getJson(Capability capability, String path) {
        try { return super.getJson(capability, path); }
        catch (AiApiException error) { throw sanitized(error); }
    }

    @Override public byte[] download(String url) {
        validateDownloadUrl(url);
        try { return super.download(url); }
        catch (AiApiException error) { throw sanitized(error); }
    }

    void validateDownloadUrl(String value) {
        try {
            URI url = URI.create(value);
            URI endpoint = URI.create(properties.getBaseUrl());
            String host = url.getHost();
            if (host == null || url.getRawUserInfo() != null || url.getFragment() != null) throw new IllegalArgumentException();
            boolean sameOrigin = url.getScheme().equalsIgnoreCase(endpoint.getScheme())
                && host.equalsIgnoreCase(endpoint.getHost()) && url.getPort() == endpoint.getPort();
            // HTTP 仅用于显式配置的本地测试 origin；远端结果必须为 HTTPS。
            if (sameOrigin && "http".equalsIgnoreCase(url.getScheme())
                && ("127.0.0.1".equals(host) || "localhost".equals(host) || "[::1]".equals(host))) return;
            if (!"https".equalsIgnoreCase(url.getScheme()) || (url.getPort() != -1 && url.getPort() != 443)) throw new IllegalArgumentException();
            String normalized = host.toLowerCase(Locale.ROOT);
            boolean approved = properties.getDownloadHosts().stream().anyMatch(pattern -> {
                String allowed = pattern.toLowerCase(Locale.ROOT);
                return allowed.startsWith("*.") ? normalized.endsWith(allowed.substring(1)) && normalized.length() > allowed.length() - 1 : normalized.equals(allowed);
            });
            if (!approved) throw new IllegalArgumentException();
        } catch (RuntimeException error) {
            throw new AiApiException("UNAPPROVED_DOWNLOAD", 0, "结果下载地址不在已审核范围", null, false);
        }
    }

    private static AiApiException sanitized(AiApiException error) {
        // 上游异常可能回显请求或签名 URL，只保留分类，不持久化秘密内容。
        return new AiApiException(error.getCode(), error.getHttpStatus(), "OpenAI Next 请求失败", null, false);
    }
}
