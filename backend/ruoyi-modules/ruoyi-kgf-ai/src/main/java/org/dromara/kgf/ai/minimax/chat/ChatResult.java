package org.dromara.kgf.ai.minimax.chat;

/**
 * 对话结果。content 已去掉 think 段；sensitive=true 表示输入或输出命中 MiniMax 敏感判定。
 */
public record ChatResult(String content, String reasoning, String finishReason,
                         int promptTokens, int completionTokens, boolean sensitive) {

    public boolean truncated() {
        return "length".equals(finishReason);
    }
}
