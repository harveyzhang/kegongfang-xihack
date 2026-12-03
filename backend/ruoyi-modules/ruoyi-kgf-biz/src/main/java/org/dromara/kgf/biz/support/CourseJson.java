package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.kgf.ai.support.JsonBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 课程 JSON 的解析、结构校验与规整。
 * <p>
 * 规则：3 节课；每节 3–5 个知识点、2 道单选题（4 个选项、answer 为 A–D）；anchors 只能引用存在的段落编号 Pn
 * （缺少 anchors 字段算错，空数组不算错——评测时按「无出处」计入覆盖率）；知识卡片最多取 5 张，缺失允许。
 * 规整：字符串去首尾空白，seq 按位置重排为 1..3，answer 取首字母大写，anchors 统一成 "P3" 形式并去重。
 * 返回的是全新对象，模型多给的字段会被丢弃。
 */
public final class CourseJson {

    public static final int LESSON_COUNT = 3;
    public static final int MIN_POINTS = 3;
    public static final int MAX_POINTS = 5;
    public static final int QUIZ_COUNT = 2;
    public static final int OPTION_COUNT = 4;
    public static final int MAX_CARDS = 5;

    private static final int MAX_ERRORS = 8;
    private static final int MAX_ANCHOR_DIGITS = 4;
    private static final Pattern ANCHOR = Pattern.compile("^[Pp]\\s*(\\d+)$");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CourseJson() {
    }

    /** 本类使用的普通 ObjectMapper（不是应用共享的那个：共享的会把 Long / BigDecimal 序列化成字符串）。 */
    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /** 读库里的 JSON 文本；空白或不是合法 JSON 时返回 null。 */
    public static JsonNode readOrNull(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** 读库里的 JSON 数组文本；缺失或不是数组时返回空数组。 */
    public static JsonNode readArray(String json) {
        JsonNode node = readOrNull(json);
        return node != null && node.isArray() ? node : MAPPER.createArrayNode();
    }

    /** 取出模型输出里的 JSON 对象并解析。 */
    public static JsonNode parse(String modelOutput) {
        String json;
        try {
            json = JsonBlock.extractObject(modelOutput);
        } catch (IllegalArgumentException e) {
            throw new CourseJsonException(e.getMessage());
        }
        try {
            return MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            String detail = e.getOriginalMessage() == null ? "" : e.getOriginalMessage().lines().findFirst().orElse("");
            throw new CourseJsonException("JSON 语法错误：" + detail);
        }
    }

    /** 校验并规整整个课程对象（title、summary、lessons、cards）；paraCount 为资料段数。 */
    public static ObjectNode validate(JsonNode root, int paraCount) {
        Errors errors = new Errors();
        ObjectNode out = MAPPER.createObjectNode();
        if (root == null || !root.isObject()) {
            throw new CourseJsonException("顶层必须是一个 JSON 对象");
        }
        out.put("title", requireText(root, "title", "title", errors));
        out.put("summary", requireText(root, "summary", "summary", errors));
        out.set("lessons", lessons(root.path("lessons"), paraCount, "lessons", errors));
        out.set("cards", cards(root.path("cards"), paraCount, errors));
        errors.throwIfAny();
        return out;
    }

    /** 校验并规整课节数组（创作者编辑后的中文课节同样走这套规则）。 */
    public static ArrayNode validateLessons(JsonNode lessons, int paraCount) {
        Errors errors = new Errors();
        ArrayNode out = lessons(lessons == null ? MAPPER.missingNode() : lessons, paraCount, "lessons", errors);
        errors.throwIfAny();
        return out;
    }

    private static ArrayNode lessons(JsonNode node, int paraCount, String path, Errors errors) {
        ArrayNode out = MAPPER.createArrayNode();
        if (!node.isArray()) {
            errors.add(path + " 必须是数组");
            return out;
        }
        if (node.size() != LESSON_COUNT) {
            errors.add(path + " 应有 " + LESSON_COUNT + " 节课，实际 " + node.size() + " 节");
        }
        int index = 0;
        for (JsonNode item : node) {
            index++;
            String p = path + "[" + index + "]";
            ObjectNode lesson = MAPPER.createObjectNode();
            lesson.put("seq", index);
            lesson.put("title", requireText(item, "title", p + ".title", errors));
            lesson.put("script", requireText(item, "script", p + ".script", errors));
            lesson.set("keyPoints", keyPoints(item.path("keyPoints"), paraCount, p + ".keyPoints", errors));
            lesson.set("quiz", quiz(item.path("quiz"), paraCount, p + ".quiz", errors));
            out.add(lesson);
        }
        return out;
    }

    private static ArrayNode keyPoints(JsonNode node, int paraCount, String path, Errors errors) {
        ArrayNode out = MAPPER.createArrayNode();
        if (!node.isArray()) {
            errors.add(path + " 必须是数组");
            return out;
        }
        if (node.size() < MIN_POINTS || node.size() > MAX_POINTS) {
            errors.add(path + " 应有 " + MIN_POINTS + "–" + MAX_POINTS + " 个知识点，实际 " + node.size() + " 个");
        }
        int index = 0;
        for (JsonNode item : node) {
            index++;
            String p = path + "[" + index + "]";
            ObjectNode point = MAPPER.createObjectNode();
            point.put("text", requireText(item, "text", p + ".text", errors));
            point.set("anchors", anchors(item.path("anchors"), paraCount, p + ".anchors", errors));
            out.add(point);
        }
        return out;
    }

    private static ArrayNode quiz(JsonNode node, int paraCount, String path, Errors errors) {
        ArrayNode out = MAPPER.createArrayNode();
        if (!node.isArray()) {
            errors.add(path + " 必须是数组");
            return out;
        }
        if (node.size() != QUIZ_COUNT) {
            errors.add(path + " 应有 " + QUIZ_COUNT + " 道题，实际 " + node.size() + " 道");
        }
        int index = 0;
        for (JsonNode item : node) {
            index++;
            String p = path + "[" + index + "]";
            ObjectNode question = MAPPER.createObjectNode();
            question.put("question", requireText(item, "question", p + ".question", errors));
            question.set("options", options(item.path("options"), p + ".options", errors));
            question.put("answer", answer(item.path("answer"), p + ".answer", errors));
            question.set("anchors", anchors(item.path("anchors"), paraCount, p + ".anchors", errors));
            out.add(question);
        }
        return out;
    }

    private static ArrayNode options(JsonNode node, String path, Errors errors) {
        ArrayNode out = MAPPER.createArrayNode();
        if (!node.isArray() || node.size() != OPTION_COUNT) {
            errors.add(path + " 必须是 " + OPTION_COUNT + " 个选项的数组");
            return out;
        }
        for (int i = 0; i < node.size(); i++) {
            JsonNode option = node.get(i);
            String text = option.isTextual() ? option.asText().strip() : "";
            if (text.isEmpty()) {
                errors.add(path + "[" + (i + 1) + "] 必须是非空文本");
            }
            out.add(text);
        }
        return out;
    }

    private static String answer(JsonNode node, String path, Errors errors) {
        String raw = node.isTextual() ? node.asText().strip().toUpperCase(Locale.ROOT) : "";
        if (!raw.isEmpty() && "ABCD".indexOf(raw.charAt(0)) >= 0
            && (raw.length() == 1 || !Character.isLetterOrDigit(raw.charAt(1)))) {
            return raw.substring(0, 1);
        }
        errors.add(path + " 必须是 A、B、C、D 之一");
        return "";
    }

    private static ArrayNode cards(JsonNode node, int paraCount, Errors errors) {
        ArrayNode out = MAPPER.createArrayNode();
        if (node.isMissingNode() || node.isNull()) {
            return out;
        }
        if (!node.isArray()) {
            errors.add("cards 必须是数组");
            return out;
        }
        int index = 0;
        for (JsonNode item : node) {
            if (out.size() >= MAX_CARDS) {
                break;
            }
            index++;
            String p = "cards[" + index + "]";
            ObjectNode card = MAPPER.createObjectNode();
            card.put("title", requireText(item, "title", p + ".title", errors));
            card.put("body", requireText(item, "body", p + ".body", errors));
            card.set("anchors", anchors(item.path("anchors"), paraCount, p + ".anchors", errors));
            out.add(card);
        }
        return out;
    }

    private static ArrayNode anchors(JsonNode node, int paraCount, String path, Errors errors) {
        ArrayNode out = MAPPER.createArrayNode();
        if (!node.isArray()) {
            errors.add(path + " 必须是段落编号数组，例如 [\"P1\"]");
            return out;
        }
        List<String> seen = new ArrayList<>();
        for (JsonNode item : node) {
            String raw = item.isTextual() ? item.asText().strip() : item.isIntegralNumber() ? "P" + item.asLong() : "";
            Matcher m = ANCHOR.matcher(raw);
            int number = -1;
            if (m.matches() && m.group(1).length() <= MAX_ANCHOR_DIGITS) {
                number = Integer.parseInt(m.group(1));
            }
            if (number < 1 || number > paraCount) {
                errors.add(path + " 引用了不存在的段落 " + raw + "（原文只有 P1–P" + paraCount + "）");
                continue;
            }
            String label = "P" + number;
            if (!seen.contains(label)) {
                seen.add(label);
                out.add(label);
            }
        }
        return out;
    }

    private static String requireText(JsonNode parent, String field, String path, Errors errors) {
        JsonNode node = parent.path(field);
        String text = node.isTextual() ? node.asText().strip() : "";
        if (text.isEmpty()) {
            errors.add(path + " 必须是非空文本");
        }
        return text;
    }

    /** 错误收集：最多保留前 8 条，避免修复提示过长。 */
    private static final class Errors {

        private final List<String> messages = new ArrayList<>();
        private int dropped;

        void add(String message) {
            if (messages.size() < MAX_ERRORS) {
                messages.add(message);
            } else {
                dropped++;
            }
        }

        void throwIfAny() {
            if (messages.isEmpty()) {
                return;
            }
            String more = dropped > 0 ? "；另有 " + dropped + " 处类似问题" : "";
            throw new CourseJsonException(String.join("；", messages) + more);
        }
    }
}
