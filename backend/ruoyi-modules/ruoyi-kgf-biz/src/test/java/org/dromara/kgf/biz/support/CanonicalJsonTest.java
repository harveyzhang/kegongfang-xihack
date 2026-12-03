package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@Tag("dev")
class CanonicalJsonTest {

    private static JsonNode json(String text) {
        return CourseJson.readOrNull(text);
    }

    private static CanonicalJson.LessonContent lesson(int seq, String script, String keyPoints) {
        return new CanonicalJson.LessonContent(seq, "标题" + seq, script, json(keyPoints),
            json("[{\"question\":\"题？\",\"options\":[\"甲\",\"乙\",\"丙\",\"丁\"],\"answer\":\"A\",\"anchors\":[\"P1\"]}]"));
    }

    @Test
    void producesSortedKeysCompactUtf8WithoutEscapingChinese() {
        String text = CanonicalJson.course("课程", "简介", 2,
            List.of(new CanonicalJson.LessonContent(1, "标题", "讲稿", json("[{\"text\":\"甲\",\"anchors\":[\"P1\"]}]"),
                json("[]"))));
        assertEquals("{\"lessons\":[{\"keyPoints\":[{\"anchors\":[\"P1\"],\"text\":\"甲\"}],\"quiz\":[],"
            + "\"script\":\"讲稿\",\"seq\":1,\"title\":\"标题\"}],\"summary\":\"简介\",\"title\":\"课程\",\"version\":2}", text);
    }

    @Test
    void isIndependentOfKeyOrderAndLessonOrder() {
        String a = CanonicalJson.course("课程", "简介", 1, List.of(
            lesson(1, "甲", "[{\"text\":\"点\",\"anchors\":[\"P1\"]}]"),
            lesson(2, "乙", "[{\"anchors\":[\"P2\"],\"text\":\"点二\"}]")));
        // MySQL 的 JSON 列会重排键；课节顺序也可能不同
        String b = CanonicalJson.course("课程", "简介", 1, List.of(
            lesson(2, "乙", "[{\"anchors\":[\"P2\"],\"text\":\"点二\"}]"),
            lesson(1, "甲", "[{\"anchors\":[\"P1\"],\"text\":\"点\"}]")));
        assertEquals(a, b);
        assertFalse(a.contains(" "));
    }

    @Test
    void changingOneCharacterChangesTheHashAndRestoringBringsItBack() {
        String original = "开店前三十分钟到岗";
        String tampered = TamperDemo.tamper(original).tampered();
        String h1 = CanonicalJson.contentHash("课程", "简介", 1, List.of(lesson(1, original, "[]")));
        String h2 = CanonicalJson.contentHash("课程", "简介", 1, List.of(lesson(1, tampered, "[]")));
        String h3 = CanonicalJson.contentHash("课程", "简介", 1,
            List.of(lesson(1, TamperDemo.restore(tampered, "开"), "[]")));
        assertNotEquals(h1, h2);
        assertEquals(h1, h3);
        assertEquals(64, h1.length());
    }

    @Test
    void versionTitleAndSummaryAreAllPartOfTheContent() {
        List<CanonicalJson.LessonContent> lessons = List.of(lesson(1, "讲稿", "[]"));
        String base = CanonicalJson.contentHash("课程", "简介", 1, lessons);
        assertNotEquals(base, CanonicalJson.contentHash("课程", "简介", 2, lessons));
        assertNotEquals(base, CanonicalJson.contentHash("课程二", "简介", 1, lessons));
        assertNotEquals(base, CanonicalJson.contentHash("课程", "简介二", 1, lessons));
    }

    @Test
    void courseAndLessonEntitiesGiveTheSameHashAsTheExplicitForm() {
        KgfCourse course = new KgfCourse();
        course.setTitle("课程");
        course.setSummary("简介");
        course.setVersion(3);
        KgfLesson row = new KgfLesson();
        row.setSeq(1);
        row.setTitle("标题1");
        row.setScript("讲稿");
        row.setKeyPointsJson("[{\"text\":\"点\",\"anchors\":[\"P1\"]}]");
        row.setQuizJson("[{\"question\":\"题？\",\"options\":[\"甲\",\"乙\",\"丙\",\"丁\"],\"answer\":\"A\",\"anchors\":[\"P1\"]}]");
        String viaEntities = CanonicalJson.contentHash(course, List.of(row));
        String explicit = CanonicalJson.contentHash("课程", "简介", 3,
            List.of(lesson(1, "讲稿", "[{\"text\":\"点\",\"anchors\":[\"P1\"]}]")));
        assertEquals(explicit, viaEntities);
    }
}
