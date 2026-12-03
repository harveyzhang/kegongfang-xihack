package org.dromara.kgf.ai.minimax;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 按 MiniMax 按量价格估算单次调用成本（元，保留 4 位小数）。
 */
public final class AiCost {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    private static final BigDecimal TEN_THOUSAND = BigDecimal.valueOf(10_000);
    private static final BigDecimal SECONDS_PER_HOUR = BigDecimal.valueOf(3_600);
    private static final BigDecimal DEFAULT_SPEECH_PER_10K = new BigDecimal("3.50");
    private static final BigDecimal DEFAULT_VIDEO_PER_CLIP = new BigDecimal("4.00");

    private AiCost() {
    }

    public static BigDecimal video(MiniMaxProperties.Pricing pricing, int durationSeconds) {
        return pricing.getVideoPerClip().getOrDefault(durationSeconds, DEFAULT_VIDEO_PER_CLIP)
            .setScale(4, RoundingMode.HALF_UP);
    }

    public static BigDecimal chat(MiniMaxProperties.Pricing pricing, int promptTokens, int completionTokens) {
        return pricing.getChatInputPerMillion().multiply(BigDecimal.valueOf(promptTokens))
            .add(pricing.getChatOutputPerMillion().multiply(BigDecimal.valueOf(completionTokens)))
            .divide(MILLION, 4, RoundingMode.HALF_UP);
    }

    public static BigDecimal speech(MiniMaxProperties.Pricing pricing, String model, int billedChars) {
        BigDecimal per10k = pricing.getSpeechPer10kChars().getOrDefault(model, DEFAULT_SPEECH_PER_10K);
        return per10k.multiply(BigDecimal.valueOf(billedChars)).divide(TEN_THOUSAND, 4, RoundingMode.HALF_UP);
    }

    public static BigDecimal asr(MiniMaxProperties.Pricing pricing, double audioSeconds) {
        return pricing.getAsrPerHour().multiply(BigDecimal.valueOf(audioSeconds))
            .divide(SECONDS_PER_HOUR, 4, RoundingMode.HALF_UP);
    }

    public static BigDecimal perUnit(BigDecimal unitPrice, int units) {
        return unitPrice.multiply(BigDecimal.valueOf(units)).setScale(4, RoundingMode.HALF_UP);
    }
}
