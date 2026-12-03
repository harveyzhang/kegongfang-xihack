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
class CourseJsonTest {

    private static final int PARA_COUNT = 5;

    private static ObjectNode valid() {
        return CourseFixtures.course();
    }

    private static String errorOf(ObjectNode root) {
        return assertThrows(CourseJsonException.class, () -> CourseJson.validate(root, PARA_COUNT)).getMessage();
    }

    private static ObjectNode lesson(ObjectNode root, int index) {
        return (ObjectNode) root.get("lessons").get(index);
    }

    @Test
    void validCourseIsAcceptedAndKeepsContent() {
        ObjectNode out = CourseJson.validate(valid(), PARA_COUNT);
        assertEquals(3, out.get("lessons").size());
        assertEquals(3, out.get("lessons").get(0).get("keyPoints").size());
        assertEquals(2, out.get("lessons").get(0).get("quiz").size());
        assertEquals("门店新员工上岗微课", out.get("title").asText());
        assertEquals(3, out.get("cards").size());
    }

    @Test
    void normalizesSeqAnchorsAnswersAndDropsUnknownFields() {
        ObjectNode root = valid();
        root.put("extra", "多余字段");
        lesson(root, 0).put("seq", 7);
        lesson(root, 1).put("seq", 8);
        lesson(root, 2).put("seq", 9);
        ObjectNode point = (ObjectNode) lesson(root, 0).get("keyPoints").get(0);
        ArrayNode anchors = point.putArray("anchors");
        anchors.add(" p2 ").add("P2").add(3);
        ObjectNode question = (ObjectNode) lesson(root, 0).get("quiz").get(0);
        question.put("answer", " b. ");

        ObjectNode out = CourseJson.validate(root, PARA_COUNT);
        assertTrue(!out.has("extra"));
        assertEquals(1, out.get("lessons").get(0).get("seq").asInt());
        assertEquals(3, out.get("lessons").get(2).get("seq").asInt());
        assertEquals("[\"P2\",\"P3\"]", out.get("lessons").get(0).get("keyPoints").get(0).get("anchors").toString());
        assertEquals("B", out.get("lessons").get(0).get("quiz").get(0).get("answer").asText());
    }

    @Test
    void emptyAnchorsAreAllowedButMissingOnesAreNot() {
        ObjectNode root = valid();
        ((ObjectNode) lesson(root, 0).get("keyPoints").get(0)).putArray("anchors");
        ObjectNode out = CourseJson.validate(root, PARA_COUNT);
        assertEquals(0, out.get("lessons").get(0).get("keyPoints").get(0).get("anchors").size());

        ObjectNode broken = valid();
        ((ObjectNode) lesson(broken, 0).get("keyPoints").get(0)).remove("anchors");
        assertTrue(errorOf(broken).contains("lessons[1].keyPoints[1].anchors"));
    }

    @Test
    void rejectsAnchorsToParagraphsThatDoNotExist() {
        ObjectNode root = valid();
        ((ObjectNode) lesson(root, 1).get("keyPoints").get(0)).putArray("anchors").add("P9");
        String error = errorOf(root);
        assertTrue(error.contains("P9"), error);
        assertTrue(error.contains("P1–P5"), error);

        ObjectNode zero = valid();
        ((ObjectNode) lesson(zero, 0).get("quiz").get(0)).putArray("anchors").add("P0");
        assertTrue(errorOf(zero).contains("P0"));

        ObjectNode garbage = valid();
        ((ObjectNode) lesson(garbage, 0).get("quiz").get(0)).putArray("anchors").add("第三段");
        assertTrue(errorOf(garbage).contains("第三段"));
    }

    @Test
    void rejectsWrongLessonCount() {
        ObjectNode root = valid();
        ((ArrayNode) root.get("lessons")).remove(2);
        assertTrue(errorOf(root).contains("应有 3 节课，实际 2 节"));
    }

    @Test
    void rejectsKeyPointCountOutsideThreeToFive() {
        ObjectNode root = valid();
        ((ArrayNode) lesson(root, 0).get("keyPoints")).remove(2);
        assertTrue(errorOf(root).contains("lessons[1].keyPoints 应有 3–5 个知识点，实际 2 个"));

        ObjectNode many = valid();
        ArrayNode points = (ArrayNode) lesson(many, 0).get("keyPoints");
        for (int i = 0; i < 3; i++) {
            points.add(points.get(0).deepCopy());
        }
        assertTrue(errorOf(many).contains("实际 6 个"));

        // 边界：5 个可以
        ObjectNode five = valid();
        ArrayNode fivePoints = (ArrayNode) lesson(five, 0).get("keyPoints");
        fivePoints.add(fivePoints.get(0).deepCopy());
        fivePoints.add(fivePoints.get(0).deepCopy());
        assertEquals(5, CourseJson.validate(five, PARA_COUNT).get("lessons").get(0).get("keyPoints").size());
    }

    @Test
    void rejectsQuizProblems() {
        ObjectNode count = valid();
        ((ArrayNode) lesson(count, 0).get("quiz")).remove(1);
        assertTrue(errorOf(count).contains("应有 2 道题"));

        ObjectNode options = valid();
        ((ArrayNode) ((ObjectNode) lesson(options, 0).get("quiz").get(0)).get("options")).remove(3);
        assertTrue(errorOf(options).contains("lessons[1].quiz[1].options 必须是 4 个选项"));

        ObjectNode answer = valid();
        ((ObjectNode) lesson(answer, 2).get("quiz").get(1)).put("answer", "E");
        assertTrue(errorOf(answer).contains("lessons[3].quiz[2].answer 必须是 A、B、C、D 之一"));

        ObjectNode blankOption = valid();
        ((ArrayNode) ((ObjectNode) lesson(blankOption, 0).get("quiz").get(0)).get("options")).set(1, " ");
        assertTrue(errorOf(blankOption).contains("options[2] 必须是非空文本"));
    }

    @Test
    void rejectsBlankTextFields() {
        ObjectNode root = valid();
        root.put("title", " ");
        lesson(root, 0).put("script", "");
        String error = errorOf(root);
        assertTrue(error.contains("title 必须是非空文本"), error);
        assertTrue(error.contains("lessons[1].script 必须是非空文本"), error);
    }

    @Test
    void errorListIsCappedAtEight() {
        ObjectNode root = valid();
        for (int i = 0; i < 3; i++) {
            lesson(root, i).put("title", "").put("script", "");
            ((ObjectNode) lesson(root, i).get("quiz").get(0)).put("answer", "Z");
            ((ObjectNode) lesson(root, i).get("quiz").get(1)).put("answer", "Z");
        }
        String[] parts = errorOf(root).split("；");
        assertEquals(9, parts.length, "8 条错误加 1 条「另有 N 处」");
        assertTrue(parts[8].startsWith("另有"), parts[8]);
    }

    @Test
    void cardsAreOptionalAndCappedAtFive() {
        ObjectNode none = valid();
        none.remove("cards");
        assertEquals(0, CourseJson.validate(none, PARA_COUNT).get("cards").size());

        ObjectNode many = valid();
        ArrayNode cards = (ArrayNode) many.get("cards");
        for (int i = 0; i < 6; i++) {
            cards.add(cards.get(0).deepCopy());
        }
        assertEquals(5, CourseJson.validate(many, PARA_COUNT).get("cards").size());

        ObjectNode bad = valid();
        ((ObjectNode) bad.get("cards").get(0)).put("body", "");
        assertTrue(errorOf(bad).contains("cards[1].body"));
    }

    @Test
    void parseStripsFencesAndThinkBlocksAndReportsSyntaxErrors() {
        String json = CourseFixtures.courseJson();
        JsonNode parsed = CourseJson.parse("<think>先想想 {草稿}</think>好的：\n```json\n" + json + "\n```\n请查收");
        assertEquals("门店新员工上岗微课", parsed.get("title").asText());

        CourseJsonException noObject = assertThrows(CourseJsonException.class, () -> CourseJson.parse("没有对象"));
        assertTrue(noObject.getMessage().contains("没有 JSON 对象"));

        CourseJsonException syntax = assertThrows(CourseJsonException.class, () -> CourseJson.parse("{\"title\": }"));
        assertTrue(syntax.getMessage().startsWith("JSON 语法错误"), syntax.getMessage());

        CourseJsonException truncated = assertThrows(CourseJsonException.class,
            () -> CourseJson.parse("{\"title\":\"x\",\"lessons\":[{\"seq\":1,"));
        assertTrue(truncated.getMessage().length() > 0);
    }

    @Test
    void validateLessonsAppliesTheSameRulesForEdits() {
        ArrayNode lessons = (ArrayNode) valid().get("lessons");
        assertEquals(3, CourseJson.validateLessons(lessons, PARA_COUNT).size());
        lessons.remove(0);
        assertThrows(CourseJsonException.class, () -> CourseJson.validateLessons(lessons, PARA_COUNT));
        assertThrows(CourseJsonException.class, () -> CourseJson.validateLessons(null, PARA_COUNT));
        assertThrows(CourseJsonException.class,
            () -> CourseJson.validateLessons(CourseJson.mapper().createObjectNode(), PARA_COUNT));
    }

    @Test
    void readHelpersTolerateBadStoredJson() {
        assertEquals(null, CourseJson.readOrNull(null));
        assertEquals(null, CourseJson.readOrNull("  "));
        assertEquals(null, CourseJson.readOrNull("{bad"));
        assertEquals(0, CourseJson.readArray("{}").size());
        assertEquals(2, CourseJson.readArray("[1,2]").size());
    }
}
