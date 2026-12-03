package org.dromara.kgf.biz.support;

import org.dromara.kgf.ai.minimax.speech.SubtitleSegment;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class SubtitleSplitterTest {

    @Test
    void splitsChineseAtTerminalPunctuationKeepingThePunctuation() {
        assertEquals(List.of("大家好。", "今天学习开店准备！", "准备好了吗？"),
            SubtitleSplitter.sentences("大家好。今天学习开店准备！准备好了吗？"));
    }

    @Test
    void closingQuotesAndRepeatedTerminatorsStayWithTheirSentence() {
        assertEquals(List.of("他说：“欢迎光临。”", "然后离开。"), SubtitleSplitter.sentences("他说：“欢迎光临。”然后离开。"));
        assertEquals(List.of("真的吗？！", "好的。"), SubtitleSplitter.sentences("真的吗？！好的。"));
    }

    @Test
    void englishPeriodsSplitButDecimalsAndEllipsesDoNot() {
        assertEquals(List.of("Welcome to the store.", "The price is 3.5 yuan!", "Thanks."),
            SubtitleSplitter.sentences("Welcome to the store. The price is 3.5 yuan! Thanks."));
        // 省略号只在后面跟空白（停顿）时才算句末；紧跟字母时不切
        assertEquals(List.of("Wait...then go."), SubtitleSplitter.sentences("Wait...then go."));
        assertEquals(List.of("Wait...", "then go."), SubtitleSplitter.sentences("Wait... then go."));
    }

    @Test
    void splitsJapaneseAndNewlinesAndKeepsUnterminatedTail() {
        assertEquals(List.of("こんにちは。", "お店の準備をします！"), SubtitleSplitter.sentences("こんにちは。お店の準備をします！"));
        assertEquals(List.of("第一行", "第二行", "没有标点的结尾"), SubtitleSplitter.sentences("第一行\n第二行\r\n没有标点的结尾"));
        assertEquals(List.of(), SubtitleSplitter.sentences(null));
        assertEquals(List.of(), SubtitleSplitter.sentences("  \n "));
    }

    @Test
    void allocatesDurationByCharacterCountAndEndsExactlyOnTheTotal() {
        // 权重 4 与 7：1100 毫秒分成 400 + 700
        List<SubtitleSplitter.Line> lines = SubtitleSplitter.allocate(List.of("一二三。", "四五六七八九。"), 1100);
        assertEquals(new SubtitleSplitter.Line("一二三。", 0, 400), lines.get(0));
        assertEquals(new SubtitleSplitter.Line("四五六七八九。", 400, 1100), lines.get(1));
    }

    @Test
    void allocationIsContiguousMonotonicAndExactForAwkwardTotals() {
        List<String> sentences = List.of("甲。", "乙乙乙乙乙。", "丙丙。", "丁丁丁丁丁丁丁。", "戊。");
        List<SubtitleSplitter.Line> lines = SubtitleSplitter.allocate(sentences, 12_345);
        assertEquals(5, lines.size());
        assertEquals(0, lines.get(0).startMs());
        assertEquals(12_345, lines.get(4).endMs());
        for (int i = 1; i < lines.size(); i++) {
            assertEquals(lines.get(i - 1).endMs(), lines.get(i).startMs());
            assertTrue(lines.get(i).endMs() >= lines.get(i).startMs());
        }
    }

    @Test
    void allocationWithNothingToAllocateIsEmpty() {
        assertEquals(List.of(), SubtitleSplitter.allocate(List.of(), 1000));
        assertEquals(List.of(), SubtitleSplitter.allocate(List.of("甲。"), 0));
    }

    @Test
    void usesTheApiSubtitlesWhenThereAreEnoughOfThem() {
        List<SubtitleSegment> api = List.of(new SubtitleSegment("大家好。", 0, 900), new SubtitleSegment("开始学习。", 900, 2400));
        List<SubtitleSplitter.Line> lines = SubtitleSplitter.build("大家好。开始学习。", api, 2400);
        assertEquals(List.of(new SubtitleSplitter.Line("大家好。", 0, 900), new SubtitleSplitter.Line("开始学习。", 900, 2400)),
            lines);
    }

    @Test
    void fallsBackToSplitAndProportionWhenTheApiReturnsFewerSegmentsThanSentences() {
        List<SubtitleSegment> api = List.of(new SubtitleSegment("大家好。开始学习。再见。", 0, 3000));
        List<SubtitleSplitter.Line> lines = SubtitleSplitter.build("大家好。开始学习。再见。", api, 3000);
        assertEquals(3, lines.size());
        assertEquals("大家好。", lines.get(0).text());
        assertEquals(3000, lines.get(2).endMs());
    }

    @Test
    void fallsBackWhenTheApiReturnsNothingOrBrokenTimestamps() {
        assertEquals(2, SubtitleSplitter.build("甲甲。乙乙。", List.of(), 2000).size());
        assertEquals(2, SubtitleSplitter.build("甲甲。乙乙。", null, 2000).size());
        List<SubtitleSegment> broken = List.of(new SubtitleSegment("甲甲。", 500, 100), new SubtitleSegment("乙乙。", 600, 900));
        List<SubtitleSplitter.Line> lines = SubtitleSplitter.build("甲甲。乙乙。", broken, 2000);
        assertEquals(2000, lines.get(1).endMs());
        List<SubtitleSegment> backwards = List.of(new SubtitleSegment("甲甲。", 800, 900), new SubtitleSegment("乙乙。", 100, 200));
        assertEquals(2000, SubtitleSplitter.build("甲甲。乙乙。", backwards, 2000).get(1).endMs());
    }

    @Test
    void durationFallsBackToTheLastApiEndThenToACharacterEstimate() {
        List<SubtitleSegment> api = List.of(new SubtitleSegment("全部一段。", 0, 5000));
        List<SubtitleSplitter.Line> lines = SubtitleSplitter.build("甲甲。乙乙。丙丙。", api, 0);
        assertEquals(3, lines.size());
        assertEquals(5000, lines.get(2).endMs());

        List<SubtitleSplitter.Line> estimated = SubtitleSplitter.build("甲甲。乙乙。", List.of(), 0);
        assertEquals(2, estimated.size());
        assertTrue(estimated.get(1).endMs() >= 1000);
    }
}
