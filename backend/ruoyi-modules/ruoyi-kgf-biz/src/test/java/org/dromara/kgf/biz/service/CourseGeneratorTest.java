package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.support.CourseFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 生成与修复分支：首轮合格不修复；首轮不合格修复 1 次；修复后仍不合格则失败。 */
@Tag("dev")
class CourseGeneratorTest {

    private ChatClient chat;
    private PromptTemplateService prompts;
    private CourseGenerator generator;

    @BeforeEach
    void setUp() {
        chat = mock(ChatClient.class);
        prompts = mock(PromptTemplateService.class);
        when(prompts.render(eq("course.generate"), anyMap()))
            .thenAnswer(inv -> new RenderedPrompt("course.generate", 1, "GENERATE-PROMPT"));
        when(prompts.render(eq("course.repair"), anyMap()))
            .thenAnswer(inv -> new RenderedPrompt("course.repair", 1, "REPAIR-PROMPT"));
        generator = new CourseGenerator(chat, prompts);
    }

    private static ChatResult reply(String content) {
        return new ChatResult(content, null, "stop", 10, 20, false);
    }

    @Test
    void validFirstReplyNeedsNoRepair() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(CourseFixtures.courseJson()));

        ObjectNode course = generator.generate("门店规范", CourseFixtures.PARAGRAPHS);

        assertEquals(3, course.get("lessons").size());
        verify(chat, times(1)).chat(any(AiCallMeta.class), any(ChatRequest.class));
        verify(prompts, never()).render(eq("course.repair"), anyMap());
    }

    @Test
    void generatePromptCarriesTitleAndNumberedParagraphs() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(CourseFixtures.courseJson()));

        generator.generate("门店规范", CourseFixtures.PARAGRAPHS);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(prompts).render(eq("course.generate"), vars.capture());
        assertEquals("门店规范", vars.getValue().get("title"));
        assertTrue(vars.getValue().get("paragraphs").startsWith("[P1] 开店前三十分钟"));
        assertTrue(vars.getValue().get("paragraphs").contains("\n[P5] "));

        ArgumentCaptor<AiCallMeta> meta = ArgumentCaptor.forClass(AiCallMeta.class);
        ArgumentCaptor<ChatRequest> request = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chat).chat(meta.capture(), request.capture());
        assertEquals("course.generate", meta.getValue().scene());
        assertEquals("course.generate", meta.getValue().tplKey());
        assertFalse(request.getValue().thinking(), "课程生成要关闭 thinking");
        assertEquals("GENERATE-PROMPT", request.getValue().messages().get(0).content());
    }

    @Test
    void invalidFirstReplyIsRepairedOnceWithTheErrorAndThePreviousOutput() {
        ObjectNode broken = CourseFixtures.course();
        ((com.fasterxml.jackson.databind.node.ArrayNode) broken.get("lessons")).remove(2);
        String brokenJson = broken.toString();
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class)))
            .thenReturn(reply(brokenJson), reply("```json\n" + CourseFixtures.courseJson() + "\n```"));

        ObjectNode course = generator.generate("门店规范", CourseFixtures.PARAGRAPHS);

        assertEquals(3, course.get("lessons").size());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(prompts).render(eq("course.repair"), vars.capture());
        assertTrue(vars.getValue().get("error").contains("应有 3 节课，实际 2 节"), vars.getValue().get("error"));
        assertEquals(brokenJson, vars.getValue().get("previous"));

        ArgumentCaptor<AiCallMeta> meta = ArgumentCaptor.forClass(AiCallMeta.class);
        verify(chat, times(2)).chat(meta.capture(), any(ChatRequest.class));
        assertEquals(List.of("course.generate", "course.repair"),
            meta.getAllValues().stream().map(AiCallMeta::scene).toList());
    }

    @Test
    void textWithoutJsonAlsoTriggersRepair() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class)))
            .thenReturn(reply("抱歉，我无法完成"), reply(CourseFixtures.courseJson()));

        assertEquals(3, generator.generate("门店规范", CourseFixtures.PARAGRAPHS).get("lessons").size());
        verify(chat, times(2)).chat(any(AiCallMeta.class), any(ChatRequest.class));
    }

    @Test
    void stillInvalidAfterRepairFails() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply("{\"title\":\"只有标题\"}"));

        CourseGenerationException e = assertThrows(CourseGenerationException.class,
            () -> generator.generate("门店规范", CourseFixtures.PARAGRAPHS));

        assertTrue(e.getMessage().contains("已自动修复 1 次"), e.getMessage());
        verify(chat, times(2)).chat(any(AiCallMeta.class), any(ChatRequest.class));
    }

    @Test
    void anchorsToMissingParagraphsAreRepairedToo() {
        ObjectNode bad = CourseFixtures.course();
        ((com.fasterxml.jackson.databind.node.ObjectNode) bad.get("lessons").get(0).get("keyPoints").get(0))
            .putArray("anchors").add("P12");
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class)))
            .thenReturn(reply(bad.toString()), reply(CourseFixtures.courseJson()));

        generator.generate("门店规范", CourseFixtures.PARAGRAPHS);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(prompts).render(eq("course.repair"), vars.capture());
        assertTrue(vars.getValue().get("error").contains("P12"));
    }
}
