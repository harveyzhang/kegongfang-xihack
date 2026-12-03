package org.dromara.kgf.biz.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class ComplianceKeywordsTest {

    @ParameterizedTest
    @ValueSource(strings = {"治愈", "根治", "疗效", "药到病除", "包治", "保本", "稳赚", "高收益", "返利", "无风险"})
    void blockKeywordsAreDetectedAsBlock(String keyword) {
        List<ComplianceKeywords.Hit> hits = ComplianceKeywords.scan(Map.of("第 1 课讲稿", "本课程具有" + keyword + "的承诺"));
        assertEquals(1, hits.size());
        assertEquals(ComplianceKeywords.BLOCK, hits.get(0).level());
        assertEquals(keyword, hits.get(0).keyword());
        assertEquals("第 1 课讲稿", hits.get(0).location());
        assertTrue(hits.get(0).excerpt().contains(keyword));
    }

    @ParameterizedTest
    @ValueSource(strings = {"最", "第一", "100%", "绝对", "顶级"})
    void warnKeywordsAreDetectedAsWarn(String keyword) {
        List<ComplianceKeywords.Hit> hits = ComplianceKeywords.scan(Map.of("课程简介", "我们的方法" + keyword + "有效"));
        assertEquals(1, hits.size());
        assertEquals(ComplianceKeywords.WARN, hits.get(0).level());
    }

    @Test
    void categoriesSeparateMedicalFinanceAndAbsolute() {
        assertEquals("medical", ComplianceKeywords.scan(Map.of("a", "根治")).get(0).category());
        assertEquals("finance", ComplianceKeywords.scan(Map.of("a", "稳赚")).get(0).category());
        assertEquals("absolute", ComplianceKeywords.scan(Map.of("a", "顶级")).get(0).category());
    }

    @Test
    void cleanTextHasNoHits() {
        assertEquals(List.of(), ComplianceKeywords.scan(Map.of("a", "开店前三十分钟到岗打卡，换好工服。")));
        assertEquals(List.of(), ComplianceKeywords.scan(Map.of("a", "")));
    }

    @Test
    void blockHitsComeBeforeWarnHitsAndEachLocationIsReported() {
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put("课程标题", "最好的课");
        texts.put("第 2 课讲稿", "保证疗效，绝对安全");
        List<ComplianceKeywords.Hit> hits = ComplianceKeywords.scan(texts);
        assertEquals(ComplianceKeywords.BLOCK, hits.get(0).level());
        assertEquals("疗效", hits.get(0).keyword());
        assertEquals("第 2 课讲稿", hits.get(0).location());
        assertTrue(hits.stream().anyMatch(h -> "课程标题".equals(h.location()) && "最".equals(h.keyword())));
    }

    @Test
    void repeatedOccurrencesAreCappedPerKeywordAndLocation() {
        List<ComplianceKeywords.Hit> hits = ComplianceKeywords.scan(Map.of("a", "最最最最最最最最"));
        assertEquals(3, hits.size());
    }

    @Test
    void excerptKeepsTwelveCharactersOfContextOnEachSide() {
        String text = "一二三四五六七八九十甲乙丙丁疗效戊己庚辛壬癸子丑寅卯辰巳午未";
        ComplianceKeywords.Hit hit = ComplianceKeywords.scan(Map.of("a", text)).get(0);
        assertEquals("三四五六七八九十甲乙丙丁疗效戊己庚辛壬癸子丑寅卯辰巳", hit.excerpt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"第一天", "第一步", "第一次", "第一时间", "最后", "最近", "最少", "最多", "最终", "第一节", "第一课", "第一章"})
    void commonNonAdvertisingWordsAreNotWarned(String word) {
        assertEquals(List.of(), ComplianceKeywords.scan(Map.of("第 1 课讲稿", "上班" + word + "要记得打卡，" + word + "的细节很重要。")));
    }

    @Test
    void exceptionsOnlyCoverTheCompoundNotTheBareKeyword() {
        // 「第一天」不报，但同一句里真正的绝对化用语仍然报
        List<ComplianceKeywords.Hit> hits = ComplianceKeywords.scan(Map.of("a", "第一天上班，我们是行业第一，也是最好的选择。"));
        assertEquals(2, hits.size());
        assertTrue(hits.stream().anyMatch(h -> "第一".equals(h.keyword()) && h.excerpt().contains("行业第一")));
        assertTrue(hits.stream().anyMatch(h -> "最".equals(h.keyword()) && h.excerpt().contains("最好")));
    }

    @Test
    void exceptionWordsDoNotHideOtherSuperlatives() {
        // 「最后」「最近」不报；「最大」「最佳」「最新」仍是警告
        assertEquals(List.of(), ComplianceKeywords.scan(Map.of("a", "最后一步，最近的情况")));
        for (String word : List.of("最大优势", "最佳体验", "最新方案")) {
            List<ComplianceKeywords.Hit> hits = ComplianceKeywords.scan(Map.of("a", "最后一步：" + word));
            assertEquals(1, hits.size(), word);
            assertEquals("最", hits.get(0).keyword());
            assertTrue(hits.get(0).excerpt().contains(word));
        }
    }

    @Test
    void exceptionsDoNotApplyToBlockKeywordsAndDoNotConsumeTheCap() {
        // 阻断词不受排除列表影响
        assertEquals(1, ComplianceKeywords.scan(Map.of("a", "第一天就保证疗效")).stream()
            .filter(h -> ComplianceKeywords.BLOCK.equals(h.level())).count());
        // 被排除的出现不占用「同一位置同一关键词最多 3 处」的名额
        List<ComplianceKeywords.Hit> hits = ComplianceKeywords.scan(Map.of("a", "最后最后最后最后最大最强最优"));
        assertEquals(3, hits.size());
        assertTrue(hits.stream().allMatch(h -> "最".equals(h.keyword())));
    }

    @Test
    void everyExceptionStartsWithAWarnKeyword() {
        List<String> warnKeywords = ComplianceKeywords.RULES.stream()
            .filter(r -> ComplianceKeywords.WARN.equals(r.level())).map(ComplianceKeywords.Rule::keyword).toList();
        for (String exception : ComplianceKeywords.WARN_EXCEPTIONS) {
            assertTrue(warnKeywords.stream().anyMatch(exception::startsWith), exception);
        }
    }
}
