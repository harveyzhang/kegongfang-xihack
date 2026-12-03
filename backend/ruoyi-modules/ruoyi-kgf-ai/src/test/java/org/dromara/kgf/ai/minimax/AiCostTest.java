package org.dromara.kgf.ai.minimax;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
class AiCostTest {

    private final MiniMaxProperties.Pricing pricing = new MiniMaxProperties.Pricing();

    @Test
    void chatCostCombinesInputAndOutputPrices() {
        assertEquals(new BigDecimal("0.0189"), AiCost.chat(pricing, 1000, 2000));
    }

    @Test
    void speechCostIsPerTenThousandBilledChars() {
        assertEquals(new BigDecimal("2.4000"), AiCost.speech(pricing, "speech-2.8-turbo", 12000));
        assertEquals(new BigDecimal("0.0350"), AiCost.speech(pricing, "unknown-model", 100));
    }

    @Test
    void asrCostIsPerHourOfAudio() {
        assertEquals(new BigDecimal("0.0250"), AiCost.asr(pricing, 36.0));
    }

    @Test
    void unitCostKeepsFourDecimals() {
        assertEquals(new BigDecimal("1.0000"), AiCost.perUnit(pricing.getMusicPerTrack(), 1));
        assertEquals(new BigDecimal("0.0250"), AiCost.perUnit(pricing.getImagePerImage(), 1));
    }

    @Test
    void videoCostIsPerClipByDuration() {
        assertEquals(new BigDecimal("2.0000"), AiCost.video(pricing, 6));
        assertEquals(new BigDecimal("4.0000"), AiCost.video(pricing, 10));
        assertEquals(new BigDecimal("4.0000"), AiCost.video(pricing, 8));
    }
}
