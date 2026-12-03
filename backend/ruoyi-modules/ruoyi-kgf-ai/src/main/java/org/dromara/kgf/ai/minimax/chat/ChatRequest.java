package org.dromara.kgf.ai.minimax.chat;

import java.util.List;

/**
 * 对话请求。thinking=false 时尽量不思考直接作答（M3 关闭 thinking；M3.1 用 reasoning_effort=low）；
 * temperature、maxCompletionTokens 为空时用接口默认值与配置值。
 */
public record ChatRequest(List<ChatMessage> messages, Double temperature, Integer maxCompletionTokens, boolean thinking) {

    public static ChatRequest of(ChatMessage... messages) {
        return new ChatRequest(List.of(messages), null, null, false);
    }
}
