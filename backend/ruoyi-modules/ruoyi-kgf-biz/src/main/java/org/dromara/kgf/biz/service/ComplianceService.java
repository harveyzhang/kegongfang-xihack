package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.dromara.kgf.biz.support.ComplianceKeywords;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.CourseText;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 合规两道关：第一道关键词（阻断 / 警告），第二道模板 compliance.judge 调用模型审查。
 * 结果 compliance_json：{available, blocked, issues[{source: keyword|ai, level: block|warn, category, excerpt, reason, …}],
 * judgeError?, checkedAt}。有任何 block 级问题则 blocked=true，不允许发布。
 * 第二道关调用失败时不让管线失败：记录 judgeError，由调用方把课程置为须人工确认。
 */
@Service
@RequiredArgsConstructor
public class ComplianceService {

    static final String JUDGE = "compliance.judge";
    static final String SOURCE_KEYWORD = "keyword";
    static final String SOURCE_AI = "ai";

    private final ChatClient chatClient;
    private final PromptTemplateService prompts;

    /** 两道关全部执行。lessons / cards 为规整后的 JSON。 */
    public ObjectNode check(String title, String summary, JsonNode lessons, JsonNode cards) {
        List<ObjectNode> issues = new ArrayList<>(keywordIssues(title, summary, lessons, cards));
        String judgeError = null;
        try {
            issues.addAll(judge(CourseText.flatten(title, summary, lessons, cards)));
        } catch (RuntimeException e) {
            judgeError = Texts.truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 300);
        }
        return result(issues, judgeError);
    }

    /**
     * 任意文本（如分发文案）的两道关：第一道关键词逐位置扫描，第二道把全部文本交给模型审查。
     * textsByLocation 的键是位置名（如「抖音文案」），命中记录会带上它。第二道关出错时记录 judgeError 而不抛异常，
     * 由调用方决定是否放行（分发文案选择拒绝）。
     */
    public ObjectNode checkTexts(Map<String, String> textsByLocation) {
        List<ObjectNode> issues = new ArrayList<>(keywordIssues(textsByLocation));
        StringBuilder text = new StringBuilder();
        textsByLocation.forEach((location, value) -> text.append('【').append(location).append('】').append(value).append('\n'));
        String judgeError = null;
        try {
            issues.addAll(judge(text.toString()));
        } catch (RuntimeException e) {
            judgeError = Texts.truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 300);
        }
        return result(issues, judgeError);
    }

    /**
     * 创作者编辑课节后的复查：关键词关重新扫描；模型关沿用上次结果中「原文片段仍在课程文本里」的问题，
     * 已被改掉的自然消失（不重新调用模型）。
     */
    public ObjectNode recheck(String previousComplianceJson, String title, String summary, JsonNode lessons, JsonNode cards) {
        List<ObjectNode> issues = new ArrayList<>(keywordIssues(title, summary, lessons, cards));
        String judgeError = null;
        if (previousComplianceJson != null && !previousComplianceJson.isBlank()) {
            try {
                JsonNode previous = CourseJson.mapper().readTree(previousComplianceJson);
                String text = compact(CourseText.flatten(title, summary, lessons, cards));
                for (JsonNode issue : previous.path("issues")) {
                    String excerpt = compact(issue.path("excerpt").asText(""));
                    if (SOURCE_AI.equals(issue.path("source").asText()) && !excerpt.isEmpty() && text.contains(excerpt)) {
                        issues.add((ObjectNode) issue.deepCopy());
                    }
                }
                if (previous.hasNonNull("judgeError")) {
                    judgeError = previous.get("judgeError").asText();
                }
            } catch (Exception e) {
                // 上次的结果不可读：只保留关键词关的最新结果
            }
        }
        return result(issues, judgeError);
    }

    private static List<ObjectNode> keywordIssues(String title, String summary, JsonNode lessons, JsonNode cards) {
        return keywordIssues(CourseText.byLocation(title, summary, lessons, cards));
    }

    private static List<ObjectNode> keywordIssues(Map<String, String> textsByLocation) {
        List<ObjectNode> issues = new ArrayList<>();
        for (ComplianceKeywords.Hit hit : ComplianceKeywords.scan(textsByLocation)) {
            ObjectNode issue = CourseJson.mapper().createObjectNode();
            issue.put("source", SOURCE_KEYWORD);
            issue.put("level", hit.level());
            issue.put("category", hit.category());
            issue.put("excerpt", hit.excerpt());
            issue.put("reason", "命中" + (ComplianceKeywords.BLOCK.equals(hit.level()) ? "阻断" : "警告")
                + "关键词「" + hit.keyword() + "」（位置：" + hit.location() + "）");
            issue.put("keyword", hit.keyword());
            issue.put("location", hit.location());
            issues.add(issue);
        }
        return issues;
    }

    private List<ObjectNode> judge(String text) {
        RenderedPrompt prompt = prompts.render(JUDGE, Map.of("text", text));
        ChatResult result = chatClient.chat(AiCallMeta.prompt(JUDGE, prompt),
            new ChatRequest(List.of(ChatMessage.user(prompt.text())), 0.0, null, false));
        List<ObjectNode> issues = new ArrayList<>();
        JsonNode root;
        try {
            root = CourseJson.mapper().readTree(JsonBlock.extractObject(result.content()));
        } catch (Exception e) {
            throw new IllegalStateException("合规审查结果无法解析：" + e.getMessage());
        }
        for (JsonNode item : root.path("issues")) {
            String excerpt = item.path("excerpt").asText("").strip();
            String reason = item.path("reason").asText("").strip();
            if (excerpt.isEmpty() && reason.isEmpty()) {
                continue;
            }
            ObjectNode issue = CourseJson.mapper().createObjectNode();
            issue.put("source", SOURCE_AI);
            issue.put("level", ComplianceKeywords.BLOCK.equals(item.path("level").asText()) ? ComplianceKeywords.BLOCK
                : ComplianceKeywords.WARN);
            issue.put("category", item.path("category").asText("other"));
            issue.put("excerpt", excerpt);
            issue.put("reason", reason);
            issues.add(issue);
        }
        return issues;
    }

    private static ObjectNode result(List<ObjectNode> issues, String judgeError) {
        ArrayNode array = CourseJson.mapper().createArrayNode();
        boolean blocked = false;
        for (ObjectNode issue : issues) {
            array.add(issue);
            blocked |= ComplianceKeywords.BLOCK.equals(issue.path("level").asText());
        }
        ObjectNode out = CourseJson.mapper().createObjectNode();
        out.put("available", true);
        out.put("blocked", blocked);
        out.set("issues", array);
        if (judgeError != null) {
            out.put("judgeError", judgeError);
        }
        out.put("checkedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return out;
    }

    /** 去掉所有空白后再比较，容忍模型摘录时改动换行与空格。 */
    private static String compact(String text) {
        return text == null ? "" : text.replaceAll("\\s+", "");
    }
}
