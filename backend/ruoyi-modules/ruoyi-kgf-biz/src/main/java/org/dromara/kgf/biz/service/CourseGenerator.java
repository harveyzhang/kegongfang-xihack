package org.dromara.kgf.biz.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.prompt.PromptTemplateService;
import org.dromara.kgf.ai.prompt.RenderedPrompt;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.biz.support.CourseJson;
import org.dromara.kgf.biz.support.CourseJsonException;
import org.dromara.kgf.biz.support.DocParser;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 生成：模板 course.generate 调用对话模型（M3，thinking 关闭），取 JSON 对象并校验；
 * 校验失败用 course.repair 修复 1 次，仍失败抛 {@link CourseGenerationException}。
 * 只做 AI 调用与校验，不碰数据库（调用方不要把它包进事务）。
 */
@Service
@RequiredArgsConstructor
public class CourseGenerator {

    static final String GENERATE = "course.generate";
    static final String REPAIR = "course.repair";
    private static final double TEMPERATURE = 0.3;

    private final ChatClient chatClient;
    private final PromptTemplateService prompts;

    /** 返回规整后的课程对象 {title, summary, lessons, cards}；paragraphs 为资料段落（第 i 段编号 P(i+1)）。 */
    public ObjectNode generate(String title, List<String> paragraphs) {
        RenderedPrompt prompt = prompts.render(GENERATE,
            Map.of("title", title, "paragraphs", DocParser.numbered(paragraphs)));
        ChatResult first = chat(prompt);
        String error;
        try {
            return validated(first.content(), paragraphs.size());
        } catch (CourseJsonException e) {
            error = e.getMessage();
        }
        RenderedPrompt repair = prompts.render(REPAIR, Map.of("error", error, "previous", first.content()));
        ChatResult second = chat(repair);
        try {
            return validated(second.content(), paragraphs.size());
        } catch (CourseJsonException e) {
            throw new CourseGenerationException("课程生成结果仍不符合要求（已自动修复 1 次）：" + e.getMessage());
        }
    }

    private ChatResult chat(RenderedPrompt prompt) {
        return chatClient.chat(AiCallMeta.prompt(prompt.key(), prompt),
            new ChatRequest(List.of(ChatMessage.user(prompt.text())), TEMPERATURE, null, false));
    }

    private static ObjectNode validated(String content, int paraCount) {
        return CourseJson.validate(CourseJson.parse(content), paraCount);
    }
}
