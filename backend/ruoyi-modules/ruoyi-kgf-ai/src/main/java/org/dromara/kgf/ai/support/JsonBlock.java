package org.dromara.kgf.ai.support;

import java.util.regex.Pattern;

/**
 * 从模型输出中取出 JSON 对象文本：先去掉 think 段，再截取首个 '{' 到最后一个 '}'（代码围栏与前后说明随之丢弃）。
 */
public final class JsonBlock {

    private static final Pattern THINK = Pattern.compile("(?s)<think>.*?</think>");

    private JsonBlock() {
    }

    public static String extractObject(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("模型输出为空");
        }
        String cleaned = THINK.matcher(text).replaceAll("");
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("模型输出中没有 JSON 对象");
        }
        return cleaned.substring(start, end + 1);
    }
}
