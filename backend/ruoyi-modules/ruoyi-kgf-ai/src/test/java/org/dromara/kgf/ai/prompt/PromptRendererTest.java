package org.dromara.kgf.ai.prompt;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class PromptRendererTest {

    @Test
    void replacesVariables() {
        assertEquals("你好，课工坊", PromptRenderer.render("你好，${name}", Map.of("name", "课工坊")));
    }

    @Test
    void keepsTextWithoutVariables() {
        assertEquals("无变量", PromptRenderer.render("无变量", Map.of()));
    }

    @Test
    void leavesBracesAndLoneDollarAlone() {
        // 只有 "${" 才开始一个占位符；提示词里常见的 JSON 示例、孤立的 $ 和 {x} 必须原样保留
        String template = "输出 JSON：{\"title\": \"x\"}，价格 $5，占位 {name}";
        assertEquals(template, PromptRenderer.render(template, Map.of()));
    }

    @Test
    void acceptsLettersDigitsAndUnderscoreInNames() {
        assertEquals("xy", PromptRenderer.render("${a_1}${B2}", Map.of("a_1", "x", "B2", "y")));
    }

    @Test
    void failsOnMissingVariable() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> PromptRenderer.render("${a}${b}", Map.of("a", "1")));
        assertEquals("提示词变量缺失: b", e.getMessage());
    }

    @Test
    void nullValueIsReportedAsMissingByName() {
        Map<String, String> vars = new HashMap<>();
        vars.put("a", null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> PromptRenderer.render("${a}", vars));
        assertEquals("提示词变量缺失: a", e.getMessage());
    }

    @Test
    void rejectsMalformedPlaceholder() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> PromptRenderer.render("课程：${课程名}", Map.of()));
        assertEquals("提示词变量名不合法: 课程名", e.getMessage());
    }

    @Test
    void rejectsEveryNonIdentifierName() {
        // 名字合法性先于变量查找：即使 vars 里恰好有同名的键，也不能放行
        for (String bad : new String[] {"课程名", "user-name", " name ", "1st", "_x", "a.b", ""}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PromptRenderer.render("${" + bad + "}", Map.of(bad, "x")), "名字: [" + bad + "]");
            assertEquals("提示词变量名不合法: " + bad, e.getMessage());
        }
    }

    @Test
    void dollarSignInValueIsLiteral() {
        assertEquals("价格$5", PromptRenderer.render("价格${p}", Map.of("p", "$5")));
    }

    @Test
    void backslashInValueIsLiteral() {
        // 末尾的反斜杠在没有 quoteReplacement 时会让 appendReplacement 抛异常
        assertEquals("路径C:\\temp\\new\\", PromptRenderer.render("路径${p}", Map.of("p", "C:\\temp\\new\\")));
    }

    @Test
    void placeholderInValueIsNotExpandedAgain() {
        assertEquals("${b}", PromptRenderer.render("${a}", Map.of("a", "${b}", "b", "X")));
    }
}
