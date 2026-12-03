package org.dromara.kgf.biz.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("dev")
class TamperDemoTest {

    @Test
    void replacesTheFirstCharacterWithTheMarkAndKeepsTheOriginal() {
        TamperDemo.Result result = TamperDemo.tamper("大家好，欢迎学习。");
        assertEquals("＊家好，欢迎学习。", result.tampered());
        assertEquals("大", result.original());
        assertEquals("＊", TamperDemo.MARK);
    }

    @Test
    void restoreBringsTheOriginalBack() {
        String script = "开店前三十分钟到岗。";
        TamperDemo.Result result = TamperDemo.tamper(script);
        assertEquals(script, TamperDemo.restore(result.tampered(), result.original()));
    }

    @Test
    void worksOnSupplementaryCharactersWithoutSplittingThem() {
        String script = "𠮷野家开店。";
        TamperDemo.Result result = TamperDemo.tamper(script);
        assertEquals("𠮷", result.original());
        assertEquals("＊野家开店。", result.tampered());
        assertEquals(script, TamperDemo.restore(result.tampered(), result.original()));
    }

    @Test
    void emptyScriptCannotBeTamperedAndRestoreLeavesEditedScriptsAlone() {
        assertNull(TamperDemo.tamper(""));
        assertNull(TamperDemo.tamper(null));
        assertEquals("已被别处改过", TamperDemo.restore("已被别处改过", "大"));
        assertEquals(null, TamperDemo.restore(null, "大"));
    }
}
