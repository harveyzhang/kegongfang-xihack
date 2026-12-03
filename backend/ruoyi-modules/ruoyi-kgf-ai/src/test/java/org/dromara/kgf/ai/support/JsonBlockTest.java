package org.dromara.kgf.ai.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("dev")
class JsonBlockTest {

    @Test
    void returnsPlainObject() {
        assertEquals("{\"a\":1}", JsonBlock.extractObject("{\"a\":1}"));
    }

    @Test
    void stripsCodeFenceAndProse() {
        assertEquals("{\"a\":{\"b\":2}}", JsonBlock.extractObject("好的：\n```json\n{\"a\":{\"b\":2}}\n```\n"));
    }

    @Test
    void stripsThinkBlockBeforeSearching() {
        assertEquals("{\"x\":true}", JsonBlock.extractObject("<think>先想 {草稿}</think>{\"x\":true}"));
    }

    @Test
    void rejectsTextWithoutObject() {
        assertThrows(IllegalArgumentException.class, () -> JsonBlock.extractObject("没有 JSON"));
    }
}
