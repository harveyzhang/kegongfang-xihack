package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把课程内容摊平成文本，供合规检查使用：按「位置 → 文本」分段（关键词扫描要报位置），或拼成一整段（交给模型审查）。
 * lessons / cards 是规整后的 JSON（见 {@link CourseJson}）。
 */
public final class CourseText {

    private CourseText() {
    }

    public static Map<String, String> byLocation(String title, String summary, JsonNode lessons, JsonNode cards) {
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put("课程标题", title);
        texts.put("课程简介", summary);
        for (JsonNode lesson : lessons) {
            int seq = lesson.path("seq").asInt();
            texts.put("第 " + seq + " 课标题", lesson.path("title").asText(""));
            texts.put("第 " + seq + " 课讲稿", lesson.path("script").asText(""));
            StringBuilder points = new StringBuilder();
            for (JsonNode point : lesson.path("keyPoints")) {
                points.append(point.path("text").asText("")).append('\n');
            }
            texts.put("第 " + seq + " 课知识点", points.toString());
            StringBuilder quiz = new StringBuilder();
            for (JsonNode question : lesson.path("quiz")) {
                quiz.append(question.path("question").asText("")).append('\n');
                for (JsonNode option : question.path("options")) {
                    quiz.append(option.asText("")).append('\n');
                }
            }
            texts.put("第 " + seq + " 课测验", quiz.toString());
        }
        int index = 0;
        for (JsonNode card : cards) {
            index++;
            texts.put("知识卡片 " + index, card.path("title").asText("") + "\n" + card.path("body").asText(""));
        }
        return texts;
    }

    /** 拼成一段，每个位置一行小标题，交给模型审查。 */
    public static String flatten(String title, String summary, JsonNode lessons, JsonNode cards) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : byLocation(title, summary, lessons, cards).entrySet()) {
            if (!entry.getValue().isBlank()) {
                sb.append('【').append(entry.getKey()).append("】\n").append(entry.getValue().strip()).append("\n\n");
            }
        }
        return sb.toString().strip();
    }
}
