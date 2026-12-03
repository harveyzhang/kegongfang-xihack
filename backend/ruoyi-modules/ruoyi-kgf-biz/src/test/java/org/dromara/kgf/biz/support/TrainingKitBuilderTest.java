package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class TrainingKitBuilderTest {

    private static KgfLesson lesson(int seq, String title, String keyPoints, String quiz) {
        KgfLesson lesson = new KgfLesson();
        lesson.setSeq(seq);
        lesson.setTitle(title);
        lesson.setKeyPointsJson(keyPoints);
        lesson.setQuizJson(quiz);
        return lesson;
    }

    private static final KgfLesson L1 = lesson(1, "开店准备",
        "[{\"text\":\"提前三十分钟到岗打卡\",\"anchors\":[\"P1\"]},{\"text\":\"检查灭火器与安全通道\",\"anchors\":[\"P2\"]},{\"text\":\" \",\"anchors\":[]}]",
        "[{\"question\":\"开店前应提前多久到岗？\",\"options\":[\"10 分钟\",\"30 分钟\",\"1 小时\",\"不用提前\"],\"answer\":\"B\",\"anchors\":[\"P1\"]},"
            + "{\"question\":\"下面哪项属于安全检查？\",\"options\":[\"甲\",\"乙\",\"丙\",\"丁\"],\"answer\":\"A\",\"anchors\":[\"P2\"]}]");

    @Test
    void aLessonPlanHasObjectivesKeyPointsAndFourTimedSteps() {
        JsonNode plan = TrainingKitBuilder.lessonPlans(List.of(L1)).get(0);

        assertEquals(1, plan.path("seq").asInt());
        assertEquals("开店准备", plan.path("title").asText());
        assertEquals(30, plan.path("durationMin").asInt());
        assertEquals(2, plan.path("keyPoints").size(), "空白知识点被丢弃");
        assertEquals("能够说清并做到：提前三十分钟到岗打卡", plan.path("objectives").get(0).asText());
        JsonNode steps = plan.path("steps");
        assertEquals(List.of("导入", "讲解", "练习", "总结"), List.of(steps.get(0).path("phase").asText(), steps.get(1).path("phase").asText(),
            steps.get(2).path("phase").asText(), steps.get(3).path("phase").asText()));
        assertEquals(30, steps.get(0).path("minutes").asInt() + steps.get(1).path("minutes").asInt()
            + steps.get(2).path("minutes").asInt() + steps.get(3).path("minutes").asInt());
        assertTrue(steps.get(1).path("activity").asText().contains("提前三十分钟到岗打卡；检查灭火器与安全通道"));
        assertTrue(steps.get(2).path("activity").asText().contains("2 道测验题"));
    }

    @Test
    void exercisesAreTheQuizQuestionsWithAnswersPlusOneScenarioPerLesson() {
        JsonNode exercises = TrainingKitBuilder.exercises(List.of(L1));

        assertEquals(3, exercises.size());
        assertEquals("single_choice", exercises.get(0).path("type").asText());
        assertEquals("B", exercises.get(0).path("answer").asText());
        assertEquals(4, exercises.get(0).path("options").size());
        assertEquals(1, exercises.get(0).path("no").asInt());
        JsonNode scenario = exercises.get(2);
        assertEquals("scenario", scenario.path("type").asText());
        assertEquals(3, scenario.path("no").asInt());
        assertTrue(scenario.path("task").asText().contains("「提前三十分钟到岗打卡」"));
        assertTrue(scenario.path("task").asText().contains("「检查灭火器与安全通道」"));
    }

    @Test
    void aLessonWithoutKeyPointsOrQuizStillGetsAUsableScenario() {
        JsonNode exercises = TrainingKitBuilder.exercises(List.of(lesson(2, "应急处理", null, null)));
        assertEquals(1, exercises.size());
        assertTrue(exercises.get(0).path("task").asText().contains("「应急处理」"));
        assertEquals(0, TrainingKitBuilder.lessonPlans(List.of(lesson(2, "应急处理", null, null))).get(0).path("keyPoints").size());
    }

    @Test
    void theGuideParserKeepsTheFourPartsAndRejectsMissingOnes() {
        ObjectNode guide = TrainingKitBuilder.parseGuide("```json\n{\"overview\":\" 概述 \",\"teachingTips\":[\"甲\",\" \",\"乙\"],"
            + "\"commonMistakes\":[\"错\"],\"assessment\":\"检查\"}\n```");
        assertEquals("概述", guide.path("overview").asText());
        assertEquals(2, guide.path("teachingTips").size());
        assertEquals("检查", guide.path("assessment").asText());

        assertEquals("教师指南生成结果无法解析",
            assertThrows(TrainingKitBuilder.GuideFormatException.class, () -> TrainingKitBuilder.parseGuide("没有 JSON")).getMessage());
        assertEquals("教师指南缺少「教学目标」", assertThrows(TrainingKitBuilder.GuideFormatException.class,
            () -> TrainingKitBuilder.parseGuide("{\"teachingTips\":[\"a\"],\"commonMistakes\":[\"b\"],\"assessment\":\"c\"}")).getMessage());
        assertEquals("教师指南缺少「常见错误」", assertThrows(TrainingKitBuilder.GuideFormatException.class,
            () -> TrainingKitBuilder.parseGuide("{\"overview\":\"o\",\"teachingTips\":[\"a\"],\"commonMistakes\":[],\"assessment\":\"c\"}")).getMessage());
        assertEquals("教师指南缺少「课堂检查方式」", assertThrows(TrainingKitBuilder.GuideFormatException.class,
            () -> TrainingKitBuilder.parseGuide("{\"overview\":\"o\",\"teachingTips\":[\"a\"],\"commonMistakes\":[\"b\"],\"assessment\":\" \"}")).getMessage());
    }

    @Test
    void theGuideListsAreCappedAndLongTextIsTruncated() {
        StringBuilder tips = new StringBuilder();
        for (int i = 0; i < 15; i++) {
            tips.append(i == 0 ? "" : ",").append("\"建议").append(i).append("\"");
        }
        ObjectNode guide = TrainingKitBuilder.parseGuide("{\"overview\":\"" + "长".repeat(900) + "\",\"teachingTips\":[" + tips
            + "],\"commonMistakes\":[\"" + "错".repeat(500) + "\"],\"assessment\":\"检查\"}");
        assertEquals(600, guide.path("overview").asText().length());
        assertEquals(10, guide.path("teachingTips").size());
        assertEquals(400, guide.path("commonMistakes").get(0).asText().length());
    }

    @Test
    void theAssembledKitCarriesTheTitleVersionAndTheAiLabelForThePrintFooter() {
        ObjectNode guide = TrainingKitBuilder.parseGuide("{\"overview\":\"o\",\"teachingTips\":[\"a\"],\"commonMistakes\":[\"b\"],\"assessment\":\"c\"}");
        ObjectNode content = TrainingKitBuilder.assemble("课程", 3, "2026-10-03 17:00:00", List.of(L1), guide);

        assertEquals("课程", content.path("courseTitle").asText());
        assertEquals(3, content.path("courseVersion").asInt());
        assertEquals("2026-10-03 17:00:00", content.path("generatedAt").asText());
        assertEquals(TrainingKitBuilder.AI_LABEL, content.path("aiLabel").asText());
        assertEquals(1, content.path("lessonPlans").size());
        assertEquals(3, content.path("exercises").size());
        assertEquals("o", content.path("teacherGuide").path("overview").asText());
    }

    @Test
    void theOutlineHasOneLinePerLessonAndIsTruncated() {
        assertEquals("第 1 课 开店准备：提前三十分钟到岗打卡；检查灭火器与安全通道", CourseOutline.of(List.of(L1), 1000));
        assertEquals(10, CourseOutline.of(List.of(L1), 10).length());
    }
}
