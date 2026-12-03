package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 发布失败后的阶段续作状态：只复用同一发布版本已经成功的单元。 */
@Tag("dev")
class PublishResumeTest {

    @Test
    void completedTranslationLanguageSurvivesAnotherLanguageFailure() {
        KgfCourse course = new KgfCourse();
        course.setId(7L);
        course.setVersion(3);
        course.setExtJson("{\"tamper\":{\"original\":\"茶\"}}");

        KgfPublishPipeline.resumeState(course);
        KgfPublishPipeline.markResumeUnit(course, KgfPublishPipeline.TRANSLATE, "en");

        assertTrue(KgfPublishPipeline.resumeUnitDone(course, KgfPublishPipeline.TRANSLATE, "en"));
        assertFalse(KgfPublishPipeline.resumeUnitDone(course, KgfPublishPipeline.TRANSLATE, "ja"));
        JsonNode ext = KgfPublishPipeline.extOf(course);
        assertEquals("茶", ext.path("tamper").path("original").asText());
        assertEquals(3, ext.path("publishResume").path("version").asInt());
        assertEquals(1, ext.path("publishResume").path(KgfPublishPipeline.TRANSLATE).size());
        assertEquals("en", ext.path("publishResume").path(KgfPublishPipeline.TRANSLATE).fieldNames().next());
        assertEquals("en", KgfPublishPipeline.resumeState(course).path(KgfPublishPipeline.TRANSLATE)
            .fieldNames().next());
    }

    @Test
    void changingVersionStartsFreshResumeStateWithoutDroppingOtherExtensionData() {
        KgfCourse course = new KgfCourse();
        course.setVersion(3);
        course.setExtJson("{\"tamper\":{\"original\":\"茶\"},\"publishResume\":{\"version\":2,\"translate\":{\"en\":true}}}");

        assertFalse(KgfPublishPipeline.resumeUnitDone(course, KgfPublishPipeline.TRANSLATE, "en"));
        assertEquals("茶", KgfPublishPipeline.extOf(course).path("tamper").path("original").asText());
        assertEquals(3, KgfPublishPipeline.resumeState(course).path("version").asInt());
    }
}
