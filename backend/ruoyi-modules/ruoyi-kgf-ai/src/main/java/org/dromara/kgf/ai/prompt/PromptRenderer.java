package org.dromara.kgf.ai.prompt;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 提示词渲染：把 ${name} 替换为变量值；缺变量直接报错，避免把半成品提示词发给模型。
 * <p>
 * 模板里每个 ${...}（到第一个右花括号为止）都按变量占位符处理：名字必须是标识符（字母开头，后接字母、数字、下划线），
 * 否则抛「变量名不合法」；vars 里没有这个变量，或值为 null，抛「变量缺失」。
 * 没有转义语法，所以模板里不能写字面量 ${...}。变量值按字面插入，不会被再次展开。
 */
public final class PromptRenderer {

    /** 任何 ${...}；名字合不合法交给 NAME 判断，不合法的写法不能被原样放过。 */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]*)}");

    private static final Pattern NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9_]*");

    private PromptRenderer() {
    }

    public static String render(String template, Map<String, String> vars) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            if (!NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("提示词变量名不合法: " + name);
            }
            String value = vars.get(name);
            if (value == null) {
                throw new IllegalArgumentException("提示词变量缺失: " + name);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
