package org.dromara.kgf.ai.minimax;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
class MiniMaxPropertiesTest {

    @Test
    void optionalSpeechKeyFallsBackOnlyWhenEmptyAndDoesNotReplaceOtherCapabilities() {
        MiniMaxProperties props = new MiniMaxProperties();
        props.setApiKey("default-fixture");
        assertEquals("default-fixture", props.keyFor(Capability.SPEECH));
        props.getApiKeys().put("speech", "");
        assertEquals("default-fixture", props.keyFor(Capability.SPEECH));
        props.getApiKeys().put("speech", " ");
        assertEquals("default-fixture", props.keyFor(Capability.SPEECH));
        props.getApiKeys().put("speech", "speech-fixture");
        assertEquals("speech-fixture", props.keyFor(Capability.SPEECH));
        for (Capability capability : Capability.values()) {
            if (capability != Capability.SPEECH) assertEquals("default-fixture", props.keyFor(capability));
        }
        assertFalse(props.toString().contains("speech-fixture"));
    }

    @Test
    void toStringDoesNotExposeApiKeys() {
        MiniMaxProperties props = new MiniMaxProperties();
        props.setApiKey("SECRET-DEFAULT");
        props.getApiKeys().put("music", "SECRET-MUSIC");
        String text = props.toString();
        assertFalse(text.contains("SECRET-DEFAULT"));
        assertFalse(text.contains("SECRET-MUSIC"));
        assertTrue(text.contains("baseUrl=https://api.minimaxi.com"));
    }
}
