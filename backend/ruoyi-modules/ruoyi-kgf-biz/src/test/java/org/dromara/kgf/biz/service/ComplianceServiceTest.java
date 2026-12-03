package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.dromara.kgf.ai.minimax.AiApiException;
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

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 合规两道关：关键词（阻断 / 警告）与模型审查，及编辑后的复查。 */
@Tag("dev")
class ComplianceServiceTest {

    private ChatClient chat;
    private PromptTemplateService prompts;
    private ComplianceService service;

    @BeforeEach
    void setUp() {
        chat = mock(ChatClient.class);
        prompts = mock(PromptTemplateService.class);
        when(prompts.render(eq("compliance.judge"), anyMap()))
            .thenAnswer(inv -> new RenderedPrompt("compliance.judge", 1, "JUDGE-PROMPT"));
        service = new ComplianceService(chat, prompts);
    }

    private static ChatResult reply(String content) {
        return new ChatResult(content, null, "stop", 10, 20, false);
    }

    private static ObjectNode course() {
        return CourseFixtures.course();
    }

    private ObjectNode check(ObjectNode course) {
        return service.check(course.get("title").asText(), course.get("summary").asText(), course.get("lessons"),
            course.get("cards"));
    }

    @Test
    void cleanCourseHasNoIssuesAndIsNotBlocked() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply("{\"issues\":[]}"));

        ObjectNode result = check(course());

        assertTrue(result.get("available").asBoolean());
        assertFalse(result.get("blocked").asBoolean());
        assertEquals(0, result.get("issues").size());
        assertFalse(result.has("judgeError"));
    }

    @Test
    void judgePromptReceivesTheFlattenedCourseText() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply("{\"issues\":[]}"));

        check(course());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(prompts).render(eq("compliance.judge"), vars.capture());
        String text = vars.getValue().get("text");
        assertTrue(text.contains("门店新员工上岗微课"));
        assertTrue(text.contains("【第 1 课讲稿】"));
        assertTrue(text.contains("收银员结账时要唱收唱付"));
        ArgumentCaptor<AiCallMeta> meta = ArgumentCaptor.forClass(AiCallMeta.class);
        verify(chat).chat(meta.capture(), any(ChatRequest.class));
        assertEquals("compliance.judge", meta.getValue().scene());
    }

    @Test
    void keywordBlockMakesTheCourseBlockedAndKeepsLocationAndSource() {
        ObjectNode course = course();
        ((ObjectNode) course.get("lessons").get(1)).put("script", "按时学习，疗效显著，绝对有效。");
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply("{\"issues\":[]}"));

        ObjectNode result = check(course);

        assertTrue(result.get("blocked").asBoolean());
        JsonNode first = result.get("issues").get(0);
        assertEquals("keyword", first.get("source").asText());
        assertEquals("block", first.get("level").asText());
        assertEquals("medical", first.get("category").asText());
        assertEquals("疗效", first.get("keyword").asText());
        assertEquals("第 2 课讲稿", first.get("location").asText());
        assertTrue(first.get("excerpt").asText().contains("疗效显著"));
        assertTrue(first.get("reason").asText().contains("阻断"));
        // 警告词也被记录，但不影响是否阻断
        assertTrue(result.toString().contains("\"keyword\":\"绝对\""));
    }

    @Test
    void warnOnlyDoesNotBlock() {
        ObjectNode course = course();
        ((ObjectNode) course.get("lessons").get(0)).put("script", "这是顶级的服务流程。");
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply("{\"issues\":[]}"));

        ObjectNode result = check(course);

        assertFalse(result.get("blocked").asBoolean());
        assertEquals("warn", result.get("issues").get(0).get("level").asText());
    }

    @Test
    void judgeIssuesAreMergedWithTheAiSourceAndNormalizedLevels() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(
            "{\"issues\":["
                + "{\"category\":\"finance\",\"level\":\"block\",\"excerpt\":\"稳妥回报\",\"reason\":\"暗示收益\"},"
                + "{\"category\":\"false_ad\",\"level\":\"严重\",\"excerpt\":\"独一无二\",\"reason\":\"夸大\"},"
                + "{\"category\":\"vulgar\",\"level\":\"warn\",\"excerpt\":\"\",\"reason\":\"\"}]}"));

        ObjectNode result = check(course());

        assertTrue(result.get("blocked").asBoolean());
        ArrayNode issues = (ArrayNode) result.get("issues");
        assertEquals(2, issues.size(), "空的审查条目被丢弃");
        assertEquals("ai", issues.get(0).get("source").asText());
        assertEquals("block", issues.get(0).get("level").asText());
        assertEquals("warn", issues.get(1).get("level").asText(), "不认识的等级按警告处理");
    }

    @Test
    void failedJudgeCallIsRecordedNotFatalAndKeepsKeywordResults() {
        ObjectNode course = course();
        ((ObjectNode) course.get("lessons").get(0)).put("script", "包治百病");
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class)))
            .thenThrow(new AiApiException("TIMEOUT", 0, "请求超时", null, true));

        ObjectNode result = check(course);

        assertTrue(result.get("judgeError").asText().contains("TIMEOUT"));
        assertTrue(result.get("blocked").asBoolean(), "关键词关的阻断结果仍然有效");
    }

    @Test
    void unparsableJudgeReplyIsAJudgeError() {
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply("没问题"));

        ObjectNode result = check(course());

        assertTrue(result.has("judgeError"));
        assertFalse(result.get("blocked").asBoolean());
    }

    @Test
    void recheckAfterEditDropsFixedIssuesAndKeepsAiIssuesStillPresent() {
        ObjectNode course = course();
        ((ObjectNode) course.get("lessons").get(0)).put("script", "我们承诺稳妥回报，疗效很好。");
        when(chat.chat(any(AiCallMeta.class), any(ChatRequest.class))).thenReturn(reply(
            "{\"issues\":[{\"category\":\"finance\",\"level\":\"block\",\"excerpt\":\"稳妥回报\",\"reason\":\"暗示收益\"}]}"));
        ObjectNode before = check(course);
        assertTrue(before.get("blocked").asBoolean());

        // 创作者只删掉了「疗效很好」：模型指出的「稳妥回报」还在，仍然阻断
        ((ObjectNode) course.get("lessons").get(0)).put("script", "我们承诺稳妥回报。");
        ObjectNode partial = service.recheck(before.toString(), course.get("title").asText(),
            course.get("summary").asText(), course.get("lessons"), course.get("cards"));
        assertTrue(partial.get("blocked").asBoolean());
        assertEquals(1, partial.get("issues").size());
        assertEquals("ai", partial.get("issues").get(0).get("source").asText());

        // 两处都改掉：不再阻断，也没有再次调用模型
        ((ObjectNode) course.get("lessons").get(0)).put("script", "请按流程操作。");
        ObjectNode fixed = service.recheck(partial.toString(), course.get("title").asText(),
            course.get("summary").asText(), course.get("lessons"), course.get("cards"));
        assertFalse(fixed.get("blocked").asBoolean());
        assertEquals(0, fixed.get("issues").size());
        verify(chat, org.mockito.Mockito.times(1)).chat(any(AiCallMeta.class), any(ChatRequest.class));
    }

    @Test
    void recheckToleratesMissingOrBrokenPreviousResult() {
        ObjectNode course = course();
        ((ObjectNode) course.get("lessons").get(0)).put("script", "根治顽疾");
        ObjectNode fromNull = service.recheck(null, course.get("title").asText(), course.get("summary").asText(),
            course.get("lessons"), course.get("cards"));
        assertTrue(fromNull.get("blocked").asBoolean());
        ObjectNode fromBroken = service.recheck("{坏的", course.get("title").asText(), course.get("summary").asText(),
            course.get("lessons"), course.get("cards"));
        assertTrue(fromBroken.get("blocked").asBoolean());
        verify(chat, never()).chat(any(AiCallMeta.class), any(ChatRequest.class));
    }
}
