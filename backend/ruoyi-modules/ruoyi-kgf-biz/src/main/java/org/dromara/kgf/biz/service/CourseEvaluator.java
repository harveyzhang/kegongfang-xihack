package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.support.JsonBlock;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.DocParser;
import org.dromara.kgf.biz.support.TextOverlap;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 评测：出处覆盖率（知识点的锚点段落存在，且字符二元组重合率 ≥ 30%）与测验自检（模板 quiz.selfcheck 一次调用作答全部题，
 * 与标准答案的一致率）。任一项低于 90% 则 flagged=true（发布前须人工确认）。
 * 自检调用失败不让整条管线失败：记录 quizDetail.error，测验一致率按 0 计，课程进入人工确认。
 */
@Service
@RequiredArgsConstructor
public class CourseEvaluator {

    static final String SELF_CHECK = "quiz.selfcheck";
    /** 两项评测的合格线。 */
    static final double PASS_RATE = 0.9;

    private final ChatClient chatClient;
    private final PromptTemplateService prompts;

    /**
     * lessons 为规整后的中文课节数组；返回 eval_json：
     * {coverage（百分制）, quiz（百分制）, notes[], threshold, flagged, coverageDetail, quizDetail, evaluatedAt}。
     */
    public ObjectNode evaluate(JsonNode lessons, List<String> paragraphs) {
        ObjectMapper mapper = CourseJson.mapper();
        ArrayNode notes = mapper.createArrayNode();

        int total = 0;
        int covered = 0;
        for (JsonNode lesson : lessons) {
            int seq = lesson.path("seq").asInt();
            for (JsonNode point : lesson.path("keyPoints")) {
                total++;
                String text = point.path("text").asText("");
                List<String> anchorTexts = anchorTexts(point.path("anchors"), paragraphs);
                double ratio = TextOverlap.ratio(text, anchorTexts);
                if (ratio >= TextOverlap.THRESHOLD) {
                    covered++;
                } else {
                    notes.add("第 " + seq + " 课知识点「" + Texts.truncate(text, 24) + "」"
                        + (anchorTexts.isEmpty() ? "没有有效出处" : "与出处的重合率仅 " + percent(ratio) + "%"));
                }
            }
        }
        double coverageRate = total == 0 ? 0 : (double) covered / total;

        ObjectNode quizDetail = mapper.createObjectNode();
        double quizRate = selfCheck(lessons, paragraphs, quizDetail, notes);

        ObjectNode coverageDetail = mapper.createObjectNode();
        coverageDetail.put("total", total);
        coverageDetail.put("covered", covered);
        coverageDetail.put("overlapThreshold", (int) Math.round(TextOverlap.THRESHOLD * 100));

        ObjectNode out = mapper.createObjectNode();
        out.put("coverage", percent(coverageRate));
        out.put("quiz", percent(quizRate));
        out.set("notes", notes);
        out.put("threshold", (int) Math.round(PASS_RATE * 100));
        out.put("flagged", coverageRate < PASS_RATE || quizRate < PASS_RATE);
        out.set("coverageDetail", coverageDetail);
        out.set("quizDetail", quizDetail);
        out.put("evaluatedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return out;
    }

    private double selfCheck(JsonNode lessons, List<String> paragraphs, ObjectNode detail, ArrayNode notes) {
        ObjectMapper mapper = CourseJson.mapper();
        List<String> expected = new ArrayList<>();
        ArrayNode questions = mapper.createArrayNode();
        for (JsonNode lesson : lessons) {
            for (JsonNode quiz : lesson.path("quiz")) {
                expected.add(quiz.path("answer").asText(""));
                ObjectNode question = mapper.createObjectNode();
                question.put("no", expected.size());
                question.put("question", quiz.path("question").asText(""));
                question.set("options", quiz.path("options"));
                questions.add(question);
            }
        }
        detail.put("total", expected.size());
        detail.set("expected", toArray(expected));
        if (expected.isEmpty()) {
            detail.put("matched", 0);
            return 0;
        }
        List<String> answers = new ArrayList<>();
        try {
            RenderedPrompt prompt = prompts.render(SELF_CHECK,
                Map.of("paragraphs", DocParser.numbered(paragraphs), "questions", questions.toString()));
            ChatResult result = chatClient.chat(AiCallMeta.prompt(SELF_CHECK, prompt),
                new ChatRequest(List.of(ChatMessage.user(prompt.text())), 0.0, null, false));
            answers = parseAnswers(result.content());
        } catch (RuntimeException e) {
            detail.put("error", Texts.truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 300));
        }
        int matched = 0;
        for (int i = 0; i < expected.size(); i++) {
            String actual = i < answers.size() ? answers.get(i) : "";
            if (expected.get(i).equals(actual)) {
                matched++;
            } else if (!detail.has("error")) {
                notes.add("第 " + (i + 1) + " 题自检作答「" + (actual.isEmpty() ? "无" : actual) + "」，标准答案为「"
                    + expected.get(i) + "」");
            }
        }
        detail.put("matched", matched);
        detail.set("answers", toArray(answers));
        return (double) matched / expected.size();
    }

    /** 解析 {"answers":["A","C"]}；每项取首字母（大写），无法识别的记为空串；整体无法解析时返回空列表。 */
    static List<String> parseAnswers(String content) {
        List<String> answers = new ArrayList<>();
        try {
            JsonNode node = CourseJson.mapper().readTree(JsonBlock.extractObject(content)).path("answers");
            for (JsonNode item : node) {
                String raw = item.asText("").strip().toUpperCase(Locale.ROOT);
                answers.add(!raw.isEmpty() && "ABCD".indexOf(raw.charAt(0)) >= 0 ? raw.substring(0, 1) : "");
            }
        } catch (Exception e) {
            return List.of();
        }
        return answers;
    }

    private static List<String> anchorTexts(JsonNode anchors, List<String> paragraphs) {
        List<String> texts = new ArrayList<>();
        for (JsonNode anchor : anchors) {
            String label = anchor.asText("");
            if (label.length() > 1 && label.charAt(0) == 'P') {
                try {
                    int number = Integer.parseInt(label.substring(1));
                    if (number >= 1 && number <= paragraphs.size()) {
                        texts.add(paragraphs.get(number - 1));
                    }
                } catch (NumberFormatException ignored) {
                    // 规整后的 anchors 不会走到这里；保险起见忽略
                }
            }
        }
        return texts;
    }

    private static ArrayNode toArray(List<String> values) {
        ArrayNode array = CourseJson.mapper().createArrayNode();
        values.forEach(array::add);
        return array;
    }

    /** 比例转百分制，保留 1 位小数。 */
    private static double percent(double rate) {
        return Math.round(rate * 1000.0) / 10.0;
    }
}
