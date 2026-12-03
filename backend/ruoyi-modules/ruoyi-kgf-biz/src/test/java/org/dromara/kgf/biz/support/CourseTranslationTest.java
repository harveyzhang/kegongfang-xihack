package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class CourseTranslationTest {

    /** 中文原文（翻译输入）：title、summary、lessons，不含知识卡片。 */
    private static ObjectNode zh() {
        ObjectNode course = CourseFixtures.course();
        course.remove("cards");
        return course;
    }

    /** 一份结构相同、文字换成「英文」的译文；故意把 seq、anchors、answer 弄错，检验它们取自原文。 */
    private static ObjectNode translated() {
        ObjectNode t = zh();
        t.put("title", "Store onboarding");
        t.put("summary", "From opening to closing.");
        int lesson = 0;
        for (JsonNode l : t.get("lessons")) {
            lesson++;
            ObjectNode node = (ObjectNode) l;
            node.put("seq", 99);
            node.put("title", "Lesson " + lesson);
            node.put("script", "Hello, lesson " + lesson + ".");
            for (JsonNode p : node.get("keyPoints")) {
                ((ObjectNode) p).put("text", "Point").putArray("anchors").add("P5");
            }
            for (JsonNode q : node.get("quiz")) {
                ObjectNode question = (ObjectNode) q;
                question.put("question", "Question?");
                ArrayNode options = question.putArray("options");
                options.add("A1").add("B1").add("C1").add("D1");
                question.put("answer", "D");
            }
        }
        return t;
    }

    @Test
    void mergesTranslatedTextButKeepsStructureFieldsFromTheOriginal() {
        ObjectNode merged = CourseTranslation.merge(zh(), translated());

        assertEquals("Store onboarding", merged.get("title").asText());
        assertEquals("From opening to closing.", merged.get("summary").asText());
        JsonNode first = merged.get("lessons").get(0);
        assertEquals(1, first.get("seq").asInt());
        assertEquals("Lesson 1", first.get("title").asText());
        assertEquals("Hello, lesson 1.", first.get("script").asText());
        assertEquals("Point", first.get("keyPoints").get(0).get("text").asText());
        assertEquals("[\"P1\"]", first.get("keyPoints").get(0).get("anchors").toString());
        assertEquals("A", first.get("quiz").get(0).get("answer").asText());
        assertEquals("C", first.get("quiz").get(1).get("answer").asText());
        assertEquals("[\"P1\"]", first.get("quiz").get(0).get("anchors").toString());
        assertEquals("D1", first.get("quiz").get(0).get("options").get(3).asText());
        assertEquals(3, merged.get("lessons").size());
    }

    @Test
    void rejectsStructuralMismatches() {
        ObjectNode fewerLessons = translated();
        ((ArrayNode) fewerLessons.get("lessons")).remove(2);
        assertTrue(assertThrows(CourseJsonException.class, () -> CourseTranslation.merge(zh(), fewerLessons))
            .getMessage().contains("lessons 应有 3 节"));

        ObjectNode fewerPoints = translated();
        ((ArrayNode) fewerPoints.get("lessons").get(1).get("keyPoints")).remove(0);
        assertTrue(assertThrows(CourseJsonException.class, () -> CourseTranslation.merge(zh(), fewerPoints))
            .getMessage().contains("lessons[2].keyPoints 应有 3 个"));

        ObjectNode fewerOptions = translated();
        ((ArrayNode) fewerOptions.get("lessons").get(0).get("quiz").get(0).get("options")).remove(3);
        assertTrue(assertThrows(CourseJsonException.class, () -> CourseTranslation.merge(zh(), fewerOptions))
            .getMessage().contains("options 应有 4 个"));

        ObjectNode notArray = translated();
        notArray.put("lessons", "oops");
        assertTrue(assertThrows(CourseJsonException.class, () -> CourseTranslation.merge(zh(), notArray))
            .getMessage().contains("不是数组"));
    }

    @Test
    void rejectsBlankTranslatedText() {
        ObjectNode blankScript = translated();
        ((ObjectNode) blankScript.get("lessons").get(0)).put("script", " ");
        assertTrue(assertThrows(CourseJsonException.class, () -> CourseTranslation.merge(zh(), blankScript))
            .getMessage().contains("lessons[1].script 必须是非空文本"));

        ObjectNode blankTitle = translated();
        blankTitle.put("title", "");
        assertThrows(CourseJsonException.class, () -> CourseTranslation.merge(zh(), blankTitle));
    }

    @Test
    void languageNamesFillThePromptPlaceholder() {
        assertEquals("英文", CourseTranslation.languageName("en"));
        assertEquals("日文", CourseTranslation.languageName("ja"));
        assertThrows(IllegalArgumentException.class, () -> CourseTranslation.languageName("fr"));
    }

    @Test
    void rejectsChineseTextWhenTargetLanguageIsJapanese() {
        assertTrue(assertThrows(CourseJsonException.class, () -> CourseTranslation.merge(zh(), translated(), "ja"))
            .getMessage().contains("日文译文疑似仍为中文"));
    }

    @Test
    void acceptsJapaneseKanaAcrossTheCourse() {
        ObjectNode japanese = translated();
        japanese.put("title", "中国茶文化入門");
        japanese.put("summary", "これは日本語の講座です。");
        for (JsonNode lesson : japanese.path("lessons")) {
            ObjectNode item = (ObjectNode) lesson;
            item.put("title", "お茶の基本");
            item.put("script", "これは日本語で説明する講座です。ゆっくり確認しましょう。");
            for (JsonNode point : item.path("keyPoints")) {
                ((ObjectNode) point).put("text", "大切なポイントです");
            }
            for (JsonNode question : item.path("quiz")) {
                ((ObjectNode) question).put("question", "どれが正しいですか？");
                ArrayNode options = (ArrayNode) question.get("options");
                for (int i = 0; i < options.size(); i++) {
                    options.set(i, "正しい答え");
                }
            }
        }
        assertEquals("中国茶文化入門", CourseTranslation.merge(zh(), japanese, "ja").path("title").asText());
    }
}
