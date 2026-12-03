package org.dromara.kgf.ai.openainext;

import lombok.Data;
import lombok.ToString;
import org.dromara.kgf.ai.minimax.ApiEndpoint;
import org.dromara.kgf.ai.minimax.Capability;
import org.springframework.boot.context.properties.ConfigurationProperties;
import java.math.BigDecimal;
import java.util.List;

/** 第三方网关配置；模型标识与估算价格来自项目契约，不表示账户或价格已现场验证。 */
@Data
@ConfigurationProperties(prefix = "kgf.ai.openai-next")
public class OpenAiNextProperties implements ApiEndpoint {
    private String baseUrl = "https://api.openai-next.com";
    @ToString.Exclude private String apiKey = "";
    private int connectTimeoutSeconds = 10;
    private int requestTimeoutSeconds = 180;
    private int maxRetries = 1;
    private long retryBackoffMillis = 2000;
    private int downloadTimeoutSeconds = 120;
    private long maxDownloadBytes = 100L * 1024 * 1024;
    private long maxJsonDownloadBytes = 5L * 1024 * 1024;
    private long maxResponseBytes = 64L * 1024 * 1024;
    private String imageModel = "gpt-image-2";
    private BigDecimal imagePrice = new BigDecimal("0.30");
    private String videoModel = "doubao-seedance-2-5-260628";
    private String videoResolution = "720p";
    private String videoRatio = "16:9";
    private boolean generateAudio = true;
    private BigDecimal videoPricePerSecond = new BigDecimal("1.00");
    /** 只允许已审核的上游结果主机；增加 CDN 域名需要显式配置。 */
    private List<String> downloadHosts = List.of("openai-next.com", "*.openai-next.com", "*.volces.com");
    @Override public String keyFor(Capability capability) { return apiKey; }
}
