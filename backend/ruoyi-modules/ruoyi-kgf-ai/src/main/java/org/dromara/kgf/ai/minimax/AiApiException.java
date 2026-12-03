package org.dromara.kgf.ai.minimax;

import lombok.Getter;

/**
 * AI 接口调用失败。code 为供应方返回的状态码（如 1004、2013）或本地类别（NO_API_KEY、BAD_API_KEY、TIMEOUT、IO、BAD_RESPONSE 等）。
 */
@Getter
public class AiApiException extends RuntimeException {

    private final String code;
    private final int httpStatus;
    private final String traceId;
    private final boolean retryable;

    public AiApiException(String code, int httpStatus, String detail, String traceId, boolean retryable) {
        super("AI 接口调用失败 [" + code + "] " + detail + (traceId == null ? "" : " (trace_id=" + traceId + ")"));
        this.code = code;
        this.httpStatus = httpStatus;
        this.traceId = traceId;
        this.retryable = retryable;
    }
}
