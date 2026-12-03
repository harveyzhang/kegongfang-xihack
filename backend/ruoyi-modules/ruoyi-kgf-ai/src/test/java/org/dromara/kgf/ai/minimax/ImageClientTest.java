package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.minimax.image.ImageResult;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@Tag("dev")
class ImageClientTest extends ClientTestSupport {

    private static final byte[] PNG_HEAD = {(byte) 0x89, 0x50, 0x4E, 0x47};

    private ImageClient client;

    @BeforeEach
    void createClient() {
        client = new ImageClient(transport, props, runner);
    }

    @Test
    void decodesBase64ImagesAndRecordsCount() throws IOException {
        String encoded = Base64.getEncoder().encodeToString(PNG_HEAD);
        stub.on(ImageClient.PATH, Reply.json(200, "{\"id\":\"i1\",\"data\":{\"image_base64\":[\"" + encoded
            + "\"]},\"metadata\":{\"success_count\":\"1\",\"failed_count\":\"0\"},\"base_resp\":{\"status_code\":0}}"));
        ImageResult result = client.generate(AiCallMeta.scene("test.image"), ImageRequest.of("讲师半身像", "3:4"));
        assertEquals(1, result.images().size());
        assertArrayEquals(PNG_HEAD, result.images().get(0));
        assertEquals(0, result.blocked());
        JsonNode sent = sentBody(0);
        assertEquals("image-01", sent.path("model").asText());
        assertEquals("base64", sent.path("response_format").asText());
        assertEquals("3:4", sent.path("aspect_ratio").asText());
        assertEquals(1, sent.path("n").asInt());
        verify(recorder).success(any(), eq("images=1 blocked=0"), anyLong(), eq(0), eq(1), eq(new BigDecimal("0.0250")));
    }

    @Test
    void allBlockedRaisesEmptyImage() {
        stub.on(ImageClient.PATH, Reply.json(200,
            "{\"data\":{\"image_base64\":[]},\"metadata\":{\"success_count\":\"0\",\"failed_count\":\"1\"},\"base_resp\":{\"status_code\":0}}"));
        AiApiException e = assertThrows(AiApiException.class,
            () -> client.generate(AiCallMeta.scene("test.image"), ImageRequest.of("x", "1:1")));
        assertEquals("EMPTY_IMAGE", e.getCode());
        verify(recorder).failure(any(), anyLong(), contains("EMPTY_IMAGE"));
    }
}
