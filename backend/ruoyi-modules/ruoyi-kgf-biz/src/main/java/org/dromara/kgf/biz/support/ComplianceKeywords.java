package org.dromara.kgf.biz.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 合规第一道关：关键词扫描。阻断级关键词一旦出现就不允许发布；警告级只提示。
 */
public final class ComplianceKeywords {

    public static final String BLOCK = "block";
    public static final String WARN = "warn";

    /** category 与第二道关（模型）保持同一套取值：medical / finance / absolute 等。 */
    public record Rule(String keyword, String level, String category) {
    }

    public static final List<Rule> RULES = List.of(
        new Rule("治愈", BLOCK, "medical"),
        new Rule("根治", BLOCK, "medical"),
        new Rule("疗效", BLOCK, "medical"),
        new Rule("药到病除", BLOCK, "medical"),
        new Rule("包治", BLOCK, "medical"),
        new Rule("保本", BLOCK, "finance"),
        new Rule("稳赚", BLOCK, "finance"),
        new Rule("高收益", BLOCK, "finance"),
        new Rule("返利", BLOCK, "finance"),
        new Rule("无风险", BLOCK, "finance"),
        new Rule("最", WARN, "absolute"),
        new Rule("第一", WARN, "absolute"),
        new Rule("100%", WARN, "absolute"),
        new Rule("绝对", WARN, "absolute"),
        new Rule("顶级", WARN, "absolute"));

    /**
     * 警告词的排除列表：这些词里的「最」「第一」是日常用语而不是绝对化宣传（第一天上班、最后一步……），不报警告。
     * 每个排除词都以对应的警告词开头；只有警告级关键词适用，阻断级关键词不受影响。
     * 前五类是规格指定的词，最后三个（第一节、第一课、第一章）是课程讲稿里同类的序数用法。
     */
    public static final List<String> WARN_EXCEPTIONS = List.of(
        "第一天", "第一步", "第一次", "第一时间", "第一节", "第一课", "第一章",
        "最后", "最近", "最少", "最多", "最终");

    /** 命中记录：location 是文本位置（如「第 1 课讲稿」），excerpt 是命中词前后各约 12 个字的上下文。 */
    public record Hit(String keyword, String level, String category, String location, String excerpt) {
    }

    private static final int CONTEXT = 12;
    private static final int MAX_PER_KEYWORD_LOCATION = 3;
    private static final int MAX_HITS = 60;

    private ComplianceKeywords() {
    }

    /** 逐个位置、逐个关键词扫描（阻断级在前）；同一位置同一关键词最多记 3 处，总数最多 60 条。 */
    public static List<Hit> scan(Map<String, String> textsByLocation) {
        List<Hit> hits = new ArrayList<>();
        for (Rule rule : RULES) {
            for (Map.Entry<String, String> entry : textsByLocation.entrySet()) {
                String text = entry.getValue();
                if (text == null || text.isEmpty()) {
                    continue;
                }
                int from = 0;
                int count = 0;
                while (count < MAX_PER_KEYWORD_LOCATION && hits.size() < MAX_HITS) {
                    int index = text.indexOf(rule.keyword(), from);
                    if (index < 0) {
                        break;
                    }
                    if (WARN.equals(rule.level()) && isException(text, index, rule.keyword())) {
                        from = index + rule.keyword().length();
                        continue;
                    }
                    hits.add(new Hit(rule.keyword(), rule.level(), rule.category(), entry.getKey(),
                        excerpt(text, index, rule.keyword().length())));
                    count++;
                    from = index + rule.keyword().length();
                }
            }
        }
        return hits;
    }

    /** 命中处是否属于某个排除词（排除词以警告词开头，所以只需检查从命中位置起的文本）。 */
    private static boolean isException(String text, int index, String keyword) {
        for (String exception : WARN_EXCEPTIONS) {
            if (exception.startsWith(keyword) && text.startsWith(exception, index)) {
                return true;
            }
        }
        return false;
    }

    private static String excerpt(String text, int index, int length) {
        int start = Math.max(0, index - CONTEXT);
        int end = Math.min(text.length(), index + length + CONTEXT);
        return text.substring(start, end).replaceAll("\\s+", " ").strip();
    }
}
