package org.dromara.kgf.biz.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 语音自检的归一化与相似度。 */
@Tag("dev")
class TextSimilarityTest {

    @Test
    void chineseTokensAreCharactersWithoutPunctuationSpacesAndFullWidthForms() {
        assertEquals(List.of("开", "店", "前", "3", "0", "分", "钟"), TextSimilarity.tokens("开店前，３０ 分钟！", "zh"));
        assertEquals(List.of(), TextSimilarity.tokens("，。！？ ", "zh"));
        assertEquals(List.of(), TextSimilarity.tokens(null, "zh"));
    }

    @Test
    void japaneseTokensKeepKanaKanjiAndLongVowelMarks() {
        assertEquals(List.of("お", "店", "の", "準", "備", "を", "し", "ま", "す"),
            TextSimilarity.tokens("お店の準備を、します。", "ja"));
        assertEquals(List.of("コ", "ー", "ヒ", "ー"), TextSimilarity.tokens("コーヒー！", "ja"));
        // 半角片假名经 NFKC 与全角相同
        assertEquals(TextSimilarity.tokens("コーヒー", "ja"), TextSimilarity.tokens("ｺｰﾋｰ", "ja"));
    }

    @Test
    void englishTokensAreLowercaseWordsWithoutApostrophesOrPunctuation() {
        assertEquals(List.of("dont", "open", "the", "store", "please"),
            TextSimilarity.tokens("Don't open-the Store, please!", "en"));
        assertEquals(List.of("it", "s", "30", "minutes"), TextSimilarity.tokens("It s 30 minutes.", "en"));
        assertEquals(List.of(), TextSimilarity.tokens("  ...  ", "en"));
    }

    @Test
    void editDistanceCountsInsertDeleteSubstitute() {
        assertEquals(3, TextSimilarity.editDistance(List.of("k", "i", "t", "t", "e", "n"),
            List.of("s", "i", "t", "t", "i", "n", "g")));
        assertEquals(1, TextSimilarity.editDistance(List.of("a", "b", "c"), List.of("a", "c")));
        assertEquals(0, TextSimilarity.editDistance(List.of(), List.of()));
        assertEquals(3, TextSimilarity.editDistance(List.of(), List.of("x", "y", "z")));
        assertEquals(3, TextSimilarity.editDistance(List.of("x", "y", "z"), List.of()));
    }

    @Test
    void identicalAfterNormalizationIsOne() {
        assertEquals(1.0, TextSimilarity.similarity("大家好，欢迎学习开店准备。", "大家好 欢迎学习 开店准备", "zh"));
        assertEquals(1.0, TextSimilarity.similarity("Welcome to the store.", "welcome, to the STORE", "en"));
        assertEquals(1.0, TextSimilarity.similarity("お店の準備をします。", "お店の準備を、します", "ja"));
    }

    @Test
    void similarityIsOneMinusNormalizedEditDistance() {
        // 20 个字里错 1 个：0.95
        assertEquals(0.95, TextSimilarity.similarity("一二三四五六七八九十甲乙丙丁戊己庚辛壬癸", "一二三四五六七八九十甲乙丙丁戊己庚辛壬子", "zh"), 1e-9);
        // 英文按词：4 个词错 1 个
        assertEquals(0.75, TextSimilarity.similarity("welcome to the store", "welcome to a store", "en"), 1e-9);
        // 漏识别 5 个字，分母取较长的一边（20）：1 − 5/20
        assertEquals(0.75, TextSimilarity.similarity("一二三四五六七八九十甲乙丙丁戊己庚辛壬癸", "一二三四五六七八九十甲乙丙丁戊", "zh"), 1e-9);
    }

    @Test
    void passThresholdIsEightyFivePercentAndInclusive() {
        assertEquals(0.85, TextSimilarity.PASS_THRESHOLD, 0.0);
        // 20 个字错 3 个：恰好 0.85，算通过
        double exactly = TextSimilarity.similarity("一二三四五六七八九十甲乙丙丁戊己庚辛壬癸", "一二三四五六七八九十甲乙丙丁戊己庚甲甲甲", "zh");
        assertEquals(0.85, exactly, 1e-9);
        assertTrue(exactly >= TextSimilarity.PASS_THRESHOLD);
        // 错 4 个：0.80，不通过
        double below = TextSimilarity.similarity("一二三四五六七八九十甲乙丙丁戊己庚辛壬癸", "一二三四五六七八九十甲乙丙丁戊己甲甲甲甲", "zh");
        assertEquals(0.80, below, 1e-9);
        assertTrue(below < TextSimilarity.PASS_THRESHOLD);
    }

    @Test
    void emptyAndNoiseCases() {
        assertEquals(1.0, TextSimilarity.similarity("", "", "zh"));
        assertEquals(1.0, TextSimilarity.similarity("。。", "！！", "zh"));
        assertEquals(0.0, TextSimilarity.similarity("大家好", "", "zh"));
        assertEquals(0.0, TextSimilarity.similarity("", "hello", "en"));
        // 完全不相干
        assertTrue(TextSimilarity.similarity("开店前三十分钟到岗打卡", "今天天气晴朗适合出门散步", "zh") < 0.3);
    }
}
