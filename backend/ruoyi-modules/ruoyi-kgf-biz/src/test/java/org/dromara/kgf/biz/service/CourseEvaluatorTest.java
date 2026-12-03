package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.support.CourseFixtures;
import org.dromara.kgf.biz.support.CourseJson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 评测：出处覆盖率（二元组重合 ≥ 30%）、测验自检一致率、90% 合格线与 flagged。 */
@Tag("dev")
class CourseEvaluatorTest {

    private ChatClient chat;
    private PromptTemplateService prompts;
    private CourseEvaluator evaluator;

    @BeforeEach
    void setUp() {
        chat = mock(ChatClient.class);
        prompts = mock(PromptTemplateService.class);
        when(prompts.render(eq("quiz.selfcheck"), anyMap()))
            .thenAnswer(inv -> new RenderedPrompt("quiz.selfcheck", 1, "SELFCHECK-PROMPT"));
        evaluator = new CourseEvaluator(chat, prompts);
    }

    private static ChatResult reply(String content) {
        return new ChatResult(content, null, "stop", 10, 20, false);
    }

    private static JsonNode lessons() {
        return CourseFixtures.course().get("lessons");
    }

    /** 与 CourseFixtures 的标准答案一致：每节 A、C。 */
    private static final String ALL_RIGHT = "{\"answers\":[\"A\",\"C\",\"A\",\"C\",\"A\",\"C\"]}";

    @Test
    void perfectCourseScoresFullAndIsNotFlagged() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(ALL_RIGHT));

        ObjectNode eval = evaluator.evaluate(lessons(), CourseFixtures.PARAGRAPHS);

        assertEquals(100.0, eval.get("coverage").asDouble());
        assertEquals(100.0, eval.get("quiz").asDouble());
        assertFalse(eval.get("flagged").asBoolean());
        assertEquals(0, eval.get("notes").size());
        assertEquals(9, eval.get("coverageDetail").get("total").asInt());
        assertEquals(9, eval.get("coverageDetail").get("covered").asInt());
        assertEquals(6, eval.get("quizDetail").get("total").asInt());
        assertEquals(6, eval.get("quizDetail").get("matched").asInt());
        assertEquals(90, eval.get("threshold").asInt());
    }

    @Test
    void selfCheckPromptReceivesNumberedParagraphsAndQuestionsWithoutAnswers() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(ALL_RIGHT));

        evaluator.evaluate(lessons(), CourseFixtures.PARAGRAPHS);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(prompts).render(eq("quiz.selfcheck"), vars.capture());
        assertTrue(vars.getValue().get("paragraphs").startsWith("[P1] "));
        String questions = vars.getValue().get("questions");
        assertTrue(questions.startsWith("[{\"no\":1,\"question\":"), questions);
        assertFalse(questions.contains("\"answer\""), "不能把标准答案交给自检");
        assertFalse(questions.contains("anchors"), "也不要带出处");
        ArgumentCaptor<AiCallMeta> meta = ArgumentCaptor.forClass(AiCallMeta.class);
        verify(chat).chat(meta.capture(), any(ChatRequest.class));
        assertEquals("quiz.selfcheck", meta.getValue().scene());
    }

    @Test
    void lowQuizAgreementFlagsTheCourseAndExplainsWhy() {
        // 6 题只对 5 题 = 83.3% < 90%
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class)))
            .thenReturn(reply("好的 {\"answers\":[\"A\",\"C\",\"A\",\"C\",\"A\",\"D\"]}"));

        ObjectNode eval = evaluator.evaluate(lessons(), CourseFixtures.PARAGRAPHS);

        assertEquals(100.0, eval.get("coverage").asDouble());
        assertEquals(83.3, eval.get("quiz").asDouble());
        assertTrue(eval.get("flagged").asBoolean());
        assertEquals(5, eval.get("quizDetail").get("matched").asInt());
        assertTrue(eval.get("notes").get(0).asText().contains("第 6 题"), eval.get("notes").toString());
    }

    @Test
    void exactlyNinetyPercentPasses() {
        // 10 个知识点中 9 个有出处 = 90%：不低于合格线，不标记
        ObjectNode course = CourseFixtures.course();
        // 把第 3 节的 3 个知识点之一改成与出处无关的话，并补齐为 10 个知识点中 9 个有出处不好构造，这里用 9/10：给第 1 节加到 4 个点
        com.fasterxml.jackson.databind.node.ArrayNode points =
            (com.fasterxml.jackson.databind.node.ArrayNode) course.get("lessons").get(0).get("keyPoints");
        points.add(points.get(0).deepCopy());
        ((ObjectNode) course.get("lessons").get(2).get("keyPoints").get(0)).put("text", "完全无关的内容比如天气晴朗");
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(ALL_RIGHT));

        ObjectNode eval = evaluator.evaluate(course.get("lessons"), CourseFixtures.PARAGRAPHS);

        assertEquals(10, eval.get("coverageDetail").get("total").asInt());
        assertEquals(9, eval.get("coverageDetail").get("covered").asInt());
        assertEquals(90.0, eval.get("coverage").asDouble());
        assertFalse(eval.get("flagged").asBoolean());
    }

    @Test
    void pointsWithoutRealSourceLowerCoverageAndFlag() {
        ObjectNode course = CourseFixtures.course();
        // 3 个知识点：无关文字、锚点为空、锚点指向不相关的段落
        ((ObjectNode) course.get("lessons").get(0).get("keyPoints").get(0)).put("text", "完全无关的内容比如天气晴朗");
        ((ObjectNode) course.get("lessons").get(0).get("keyPoints").get(1)).putArray("anchors");
        ((ObjectNode) course.get("lessons").get(1).get("keyPoints").get(0)).putArray("anchors").add("P5");
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(ALL_RIGHT));

        ObjectNode eval = evaluator.evaluate(course.get("lessons"), CourseFixtures.PARAGRAPHS);

        assertEquals(6, eval.get("coverageDetail").get("covered").asInt());
        assertEquals(66.7, eval.get("coverage").asDouble());
        assertTrue(eval.get("flagged").asBoolean());
        assertEquals(3, eval.get("notes").size());
        assertTrue(eval.get("notes").toString().contains("没有有效出处"));
        assertTrue(eval.get("notes").toString().contains("重合率仅"));
    }

    @Test
    void failedSelfCheckCallIsRecordedAndFlagsInsteadOfFailingThePipeline() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class)))
            .thenThrow(new AiApiException("TIMEOUT", 0, "请求超时", null, true));

        ObjectNode eval = evaluator.evaluate(lessons(), CourseFixtures.PARAGRAPHS);

        assertEquals(0.0, eval.get("quiz").asDouble());
        assertTrue(eval.get("flagged").asBoolean());
        assertTrue(eval.get("quizDetail").get("error").asText().contains("TIMEOUT"));
        assertEquals(100.0, eval.get("coverage").asDouble());
    }

    @Test
    void parseAnswersToleratesProseCaseAndGarbage() {
        assertEquals(List.of("A", "C"), CourseEvaluator.parseAnswers("{\"answers\":[\"a\",\"C.\"]}"));
        assertEquals(List.of("B", ""), CourseEvaluator.parseAnswers("答案：```json\n{\"answers\":[\"B\",\"选项\"]}\n```"));
        assertEquals(List.of(), CourseEvaluator.parseAnswers("我不知道"));
        assertEquals(List.of(), CourseEvaluator.parseAnswers("{\"answer\":[\"A\"]}"));
    }

    @Test
    void courseJsonHelperUsedByTheEvaluatorKeepsPlainNumbers() {
        // eval_json 里的 coverage / quiz 必须是 JSON 数字，不能被应用共享 ObjectMapper 的字符串化影响
        ObjectNode eval = CourseJson.mapper().createObjectNode().put("coverage", 93.3);
        assertTrue(eval.get("coverage").isNumber());
    }
}
