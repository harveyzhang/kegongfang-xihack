package org.dromara.kgf.ai.minimax;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MiniMax 接入配置，前缀 kgf.ai.minimax。
 * Key 只经环境变量注入；apiKeys 按能力覆盖默认 Key（键见 Capability#key）。
 * 含点号的 Map 键在 YAML 中须写成 "[speech-2.8-hd]"。
 */
@Data
@ConfigurationProperties(prefix = "kgf.ai.minimax")
public class MiniMaxProperties implements ApiEndpoint {

    private String baseUrl = "https://api.minimaxi.com";
    @ToString.Exclude
    private String apiKey = "";
    @ToString.Exclude
    private Map<String, String> apiKeys = new LinkedHashMap<>();
    private int connectTimeoutSeconds = 10;
    private int requestTimeoutSeconds = 180;
    private int maxRetries = 1;
    private long retryBackoffMillis = 2000;
    /** 下载（字幕、成片）的总时限，秒；HttpRequest.timeout 只管响应头，响应体停住时靠它兜底。 */
    private int downloadTimeoutSeconds = 120;
    private long maxDownloadBytes = 300L * 1024 * 1024;
    private long maxJsonDownloadBytes = 5L * 1024 * 1024;
    private long maxResponseBytes = 64L * 1024 * 1024;
    private boolean aigcWatermark = false;

    private String chatModel = "MiniMax-M3";
    private int chatMaxCompletionTokens = 16384;
    private String speechModel = "speech-2.8-turbo";
    private Map<String, String> voices = new LinkedHashMap<>(Map.of(
        "zh", "Chinese (Mandarin)_News_Anchor",
        "en", "English_Graceful_Lady",
        "ja", "Japanese_DependableWoman"));
    private String asrModel = "asr-1.0";
    private String imageModel = "image-01";
    private String videoModel = "MiniMax-Hailuo-2.3";
    private String videoResolution = "768P";
    private String musicModel = "music-3.0";

    private Pricing pricing = new Pricing();

    /**
     * 该能力使用的 Key：apiKeys 中有非空值则用之，否则用默认 apiKey。
     */
    @Override
    public String keyFor(Capability capability) {
        String override = apiKeys.get(capability.key());
        return override == null || override.isBlank() ? apiKey : override;
    }

    /**
     * 按量价格（元），来源：MiniMax 价格页 2026-10-02。
     */
    @Data
    public static class Pricing {

        private BigDecimal chatInputPerMillion = new BigDecimal("2.10");
        private BigDecimal chatOutputPerMillion = new BigDecimal("8.40");
        private Map<String, BigDecimal> speechPer10kChars = new LinkedHashMap<>(Map.of(
            "speech-2.8-hd", new BigDecimal("3.50"),
            "speech-2.8-turbo", new BigDecimal("2.00")));
        private BigDecimal asrPerHour = new BigDecimal("2.50");
        private BigDecimal imagePerImage = new BigDecimal("0.025");
        /** 海螺 2.3 按条计价：768P 6 秒 2.00 元、10 秒 4.00 元（Token Plan 视频额度内不另扣费，仍记估算值）。 */
        private Map<Integer, BigDecimal> videoPerClip = new LinkedHashMap<>(Map.of(
            6, new BigDecimal("2.00"),
            10, new BigDecimal("4.00")));
        private BigDecimal musicPerTrack = new BigDecimal("1.00");
    }
}
