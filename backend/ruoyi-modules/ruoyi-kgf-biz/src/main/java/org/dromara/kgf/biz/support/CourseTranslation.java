package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 译文校验与合并：模型只翻译 title、summary、script、keyPoints[].text、quiz[].question、quiz[].options；
 * seq、anchors、answer 一律取中文原文，不信任模型回传的值。结构（课节数、知识点数、题数、选项数）与原文不一致就报错。
 */
public final class CourseTranslation {

    private static final int MAX_ERRORS = 6;

    private CourseTranslation() {
    }

    /** 提示词 translate.course 里的 ${language}。 */
    public static String languageName(String lang) {
        return switch (lang) {
            case "en" -> "英文";
            case "ja" -> "日文";
            default -> throw new IllegalArgumentException("不支持的翻译语言: " + lang);
        };
    }

    /**
     * zh 与返回值同形：{title, summary, lessons[{seq, title, script, keyPoints[{text, anchors}], quiz[{question, options, answer, anchors}]}]}。
     */
    public static ObjectNode merge(JsonNode zh, JsonNode translated) {
        return merge(zh, translated, null);
    }

    /** 合并并按目标语言做最低限度的脚本检查，避免中文文本被当成日文送入 TTS。 */
    public static ObjectNode merge(JsonNode zh, JsonNode translated, String lang) {
        List<String> errors = new ArrayList<>();
        ObjectNode out = CourseJson.mapper().createObjectNode();
        out.put("title", text(translated, "title", "title", errors));
        out.put("summary", text(translated, "summary", "summary", errors));
        ArrayNode lessons = out.putArray("lessons");
        JsonNode zhLessons = zh.path("lessons");
        JsonNode tLessons = translated.path("lessons");
        if (!tLessons.isArray() || tLessons.size() != zhLessons.size()) {
            errors.add("lessons 应有 " + zhLessons.size() + " 节，实际 "
                + (tLessons.isArray() ? tLessons.size() + " 节" : "不是数组"));
            throw failure(errors);
        }
        for (int i = 0; i < zhLessons.size(); i++) {
            JsonNode zhLesson = zhLessons.get(i);
            JsonNode tLesson = tLessons.get(i);
            String path = "lessons[" + (i + 1) + "]";
            ObjectNode lesson = lessons.addObject();
            lesson.put("seq", zhLesson.path("seq").asInt());
            lesson.put("title", text(tLesson, "title", path + ".title", errors));
            lesson.put("script", text(tLesson, "script", path + ".script", errors));

            ArrayNode points = lesson.putArray("keyPoints");
            JsonNode zhPoints = zhLesson.path("keyPoints");
            JsonNode tPoints = tLesson.path("keyPoints");
            if (!tPoints.isArray() || tPoints.size() != zhPoints.size()) {
                errors.add(path + ".keyPoints 应有 " + zhPoints.size() + " 个，实际 "
                    + (tPoints.isArray() ? String.valueOf(tPoints.size()) : "不是数组"));
            } else {
                for (int k = 0; k < zhPoints.size(); k++) {
                    ObjectNode point = points.addObject();
                    point.put("text", text(tPoints.get(k), "text", path + ".keyPoints[" + (k + 1) + "].text", errors));
                    point.set("anchors", zhPoints.get(k).path("anchors").deepCopy());
                }
            }

            ArrayNode quiz = lesson.putArray("quiz");
            JsonNode zhQuiz = zhLesson.path("quiz");
            JsonNode tQuiz = tLesson.path("quiz");
            if (!tQuiz.isArray() || tQuiz.size() != zhQuiz.size()) {
                errors.add(path + ".quiz 应有 " + zhQuiz.size() + " 道，实际 "
                    + (tQuiz.isArray() ? String.valueOf(tQuiz.size()) : "不是数组"));
            } else {
                for (int q = 0; q < zhQuiz.size(); q++) {
                    String qPath = path + ".quiz[" + (q + 1) + "]";
                    ObjectNode question = quiz.addObject();
                    question.put("question", text(tQuiz.get(q), "question", qPath + ".question", errors));
                    ArrayNode options = question.putArray("options");
                    JsonNode zhOptions = zhQuiz.get(q).path("options");
                    JsonNode tOptions = tQuiz.get(q).path("options");
                    if (!tOptions.isArray() || tOptions.size() != zhOptions.size()) {
                        errors.add(qPath + ".options 应有 " + zhOptions.size() + " 个");
                    } else {
                        for (int o = 0; o < tOptions.size(); o++) {
                            JsonNode option = tOptions.get(o);
                            String optionText = option.isTextual() ? option.asText().strip() : "";
                            if (optionText.isEmpty()) {
                                errors.add(qPath + ".options[" + (o + 1) + "] 必须是非空文本");
                            }
                            options.add(optionText);
                        }
                    }
                    question.put("answer", zhQuiz.get(q).path("answer").asText());
                    question.set("anchors", zhQuiz.get(q).path("anchors").deepCopy());
                }
            }
        }
        if (!errors.isEmpty()) {
            throw failure(errors);
        }
        validateLanguage(out, lang);
        return out;
    }

    private static void validateLanguage(ObjectNode translated, String lang) {
        if (!"ja".equals(lang)) {
            return;
        }
        StringBuilder text = new StringBuilder();
        text.append(translated.path("title").asText()).append(translated.path("summary").asText());
        for (JsonNode lesson : translated.path("lessons")) {
            text.append(lesson.path("title").asText()).append(lesson.path("script").asText());
            for (JsonNode point : lesson.path("keyPoints")) {
                text.append(point.path("text").asText());
            }
            for (JsonNode question : lesson.path("quiz")) {
                text.append(question.path("question").asText());
                for (JsonNode option : question.path("options")) {
                    text.append(option.asText());
                }
            }
        }
        int kana = 0;
        int cjk = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ((ch >= '\u3040' && ch <= '\u30ff')) {
                kana++;
            } else if (ch >= '\u4e00' && ch <= '\u9fff') {
                cjk++;
            }
        }
        if (kana < 8 || kana * 100 < Math.max(1, cjk) * 5) {
            throw new CourseJsonException("日文译文疑似仍为中文：未检测到足够的平假名/片假名");
        }
    }

    private static String text(JsonNode parent, String field, String path, List<String> errors) {
        JsonNode node = parent == null ? null : parent.path(field);
        String value = node != null && node.isTextual() ? node.asText().strip() : "";
        if (value.isEmpty()) {
            errors.add(path + " 必须是非空文本");
        }
        return value;
    }

    private static CourseJsonException failure(List<String> errors) {
        List<String> shown = errors.size() > MAX_ERRORS ? errors.subList(0, MAX_ERRORS) : errors;
        return new CourseJsonException("译文结构与原文不一致：" + String.join("；", shown)
            + (errors.size() > MAX_ERRORS ? "；另有 " + (errors.size() - MAX_ERRORS) + " 处" : ""));
    }
}
