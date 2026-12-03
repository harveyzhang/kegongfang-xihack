package org.dromara.kgf.biz.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class TextOverlapTest {

    @Test
    void bigramsAreTakenWithinRunsSplitByPunctuationAndSpaces() {
        assertEquals(Set.of("开店", "店前", "准备"), TextOverlap.bigrams("开店前，准备"));
        assertEquals(Set.of(), TextOverlap.bigrams("，。 ！"));
        assertEquals(Set.of(), TextOverlap.bigrams("字"));
        assertEquals(Set.of(), TextOverlap.bigrams(null));
    }

    @Test
    void latinLettersAreLowercasedAndDigitsCount() {
        assertEquals(Set.of("op", "pe", "en"), TextOverlap.bigrams("Open"));
        assertEquals(Set.of("12", "23"), TextOverlap.bigrams("123"));
    }

    @Test
    void ratioIsShareOfPointBigramsFoundInAnchors() {
        // 知识点二元组：开店 店前 前准 准备（4 个）；段落里有 开店 店前 准备（3 个命中）
        assertEquals(0.75, TextOverlap.ratio("开店前准备", List.of("开店前，准备好了")), 1e-9);
        assertEquals(1.0, TextOverlap.ratio("开店前", List.of("开店前三十分钟")), 1e-9);
        assertEquals(0.0, TextOverlap.ratio("清洁卫生", List.of("开店前三十分钟")), 1e-9);
    }

    @Test
    void anchorTextsAreUnioned() {
        // 单看任何一段都不足 100%，两段合起来才覆盖
        double single = TextOverlap.ratio("开店收银", List.of("开店前"));
        double union = TextOverlap.ratio("开店收银", List.of("开店前", "收银台"));
        assertTrue(union > single);
        assertEquals(2.0 / 3.0, union, 1e-9);
    }

    @Test
    void degenerateInputsGiveZero() {
        assertEquals(0.0, TextOverlap.ratio("字", List.of("字字字")));
        assertEquals(0.0, TextOverlap.ratio("开店前", List.of()));
        assertEquals(0.0, TextOverlap.ratio("开店前", null));
        assertEquals(0.0, TextOverlap.ratio(null, List.of("开店前")));
    }

    @Test
    void thresholdIsThirtyPercent() {
        assertEquals(0.30, TextOverlap.THRESHOLD, 0.0);
        // 恰好 3/10 的重合算有出处
        String point = "ABCDEFGHIJK"; // 10 个二元组 AB BC CD DE EF FG GH HI IJ JK
        String anchor = "ABCD";        // AB BC CD
        assertEquals(0.3, TextOverlap.ratio(point, List.of(anchor)), 1e-9);
        assertTrue(TextOverlap.ratio(point, List.of(anchor)) >= TextOverlap.THRESHOLD);
    }
}
