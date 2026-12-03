package org.dromara.kgf.ai.minimax;

import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("dev")
class VoiceCatalogClientTest extends ClientTestSupport {

    @Test
    void loadsAndDeduplicatesSystemClonedAndGeneratedVoices() throws IOException {
        stub.on(VoiceCatalogClient.PATH, Reply.json(200, """
            {"system_voice":[{"voice_id":"v1","voice_name":"新闻女声"}],
             "voice_cloning":[{"voice_id":"v2","voice_name":"我的声音"},{"voice_id":"v1","voice_name":"重复"}],
             "voice_generation":[{"voice_id":"v3","voice_name":"生成音色"}],
             "base_resp":{"status_code":0}}
            """));

        var voices = new VoiceCatalogClient(transport).list();

        assertEquals(3, voices.size());
        assertEquals("v1", voices.get(0).id());
        assertEquals("system", voices.get(0).type());
        assertEquals("voice_cloning", voices.get(1).type());
        assertEquals("voice_generation", voices.get(2).type());
    }

    @Test
    void providerErrorIsSurfacedWithoutReturningAnEmptySuccess() {
        stub.on(VoiceCatalogClient.PATH, Reply.json(200,
            "{\"base_resp\":{\"status_code\":1004,\"status_msg\":\"unauthorized\"}}"));

        assertThrows(AiApiException.class, () -> new VoiceCatalogClient(transport).list());
    }
}
