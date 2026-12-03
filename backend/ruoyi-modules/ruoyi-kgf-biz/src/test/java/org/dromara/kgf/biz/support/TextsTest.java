package org.dromara.kgf.biz.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
class TextsTest {

    @Test
    void sourceAnchorsAreRemovedFromSpokenAndPublicText() {
        assertEquals("茶树最早生长在中国西南地区。", Texts.stripSourceAnchors("茶树最早生长在中国西南地区 [P3]。"));
        assertEquals("不丢失中文锚点。", Texts.stripSourceAnchors("不丢失中文锚点［P12］。"));
        assertEquals("", Texts.stripSourceAnchors(null));
    }
}
