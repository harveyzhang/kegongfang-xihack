package org.dromara.kgf.ai.minimax;

/**
 * 一个 AI 接口供应方的连接配置：地址、按能力取 Key、超时与重试。MiniMaxProperties 与 OpenAiNextProperties 实现它。
 */
public interface ApiEndpoint {

    String getBaseUrl();

    String keyFor(Capability capability);

    int getConnectTimeoutSeconds();

    int getRequestTimeoutSeconds();

    int getMaxRetries();

    long getRetryBackoffMillis();

    /** 下载（字幕、成片）的总时限，含读取响应体，秒。 */
    default int getDownloadTimeoutSeconds() {
        return 120;
    }

    /** 下载文件的大小上限（字节）；成片按此上限。 */
    default long getMaxDownloadBytes() {
        return 300L * 1024 * 1024;
    }

    /** 下载 JSON（字幕文件）的大小上限（字节）。 */
    default long getMaxJsonDownloadBytes() {
        return 5L * 1024 * 1024;
    }

    /** 接口 JSON 响应的大小上限（字节）；语音与图片以 hex / base64 内嵌，几十 MB 以内。 */
    default long getMaxResponseBytes() {
        return 64L * 1024 * 1024;
    }
}
