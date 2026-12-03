package org.dromara.kgf.ai.openainext;

import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class OpenAiImageClientTest extends OpenAiNextClientTestSupport {
    @Test void decodesB64JsonAndSendsMappedSize() throws Exception {
        byte[] image = new byte[] {(byte) 137, 80, 78, 71};
        json("/v1/images/generations", 200, "{\"data\":[{\"b64_json\":\"" + Base64.getEncoder().encodeToString(image) + "\"}]}");
        var client = new OpenAiImageClient(transport, props, runner);
        var result = client.generate(AiCallMeta.scene("test.next.image"), ImageRequest.of("讲师", "3:4"));
        assertArrayEquals(image, result.images().getFirst());
        assertEquals("gpt-image-2", body(0).path("model").asText());
        assertEquals("1024x1536", body(0).path("size").asText());
        assertEquals("b64_json", body(0).path("response_format").asText());
        assertEquals("test-next-key", requests.getFirst().authorization().substring("Bearer ".length()));
        verify(recorder).success(any(), any(), anyLong(), eq(0), eq(1), eq(new BigDecimal("0.3000")));
    }
    @Test void emptyDataFailsAndIsRecorded() {
        json("/v1/images/generations", 200, "{\"data\":[]}");
        var failure = assertThrows(AiApiException.class, () -> new OpenAiImageClient(transport, props, runner)
            .generate(AiCallMeta.scene("test.next.empty"), ImageRequest.of("讲师", "1:1")));
        assertEquals("EMPTY_IMAGE", failure.getCode()); verify(recorder).failure(any(), anyLong(), contains("EMPTY_IMAGE"));
    }
    @Test void urlFallbackHasNoBearerAndRespectsDownloadLimit() {
        json("/v1/images/generations", 200, "{\"data\":[{\"url\":\"" + base() + "/image\"}]}");
        bytes("/image", 200, new byte[]{1,2,3,4}, "image/png");
        var client = new OpenAiImageClient(transport, props, runner);
        assertEquals(4, client.generate(AiCallMeta.scene("test.next.url"), ImageRequest.of("讲师", "1:1")).images().getFirst().length);
        assertNull(requests.get(1).authorization());
        props.setMaxDownloadBytes(2);
        assertEquals("TOO_LARGE", assertThrows(AiApiException.class, () -> client.generate(AiCallMeta.scene("test.next.limit"), ImageRequest.of("讲师", "1:1"))).getCode());
    }
    @Test void ambiguousFailureDoesNotRetryPaidImageSubmission() {
        json("/v1/images/generations", 503, "{\"error\":{\"message\":\"sensitive signed URL must not be recorded\"}}");
        var failure = assertThrows(AiApiException.class, () -> new OpenAiImageClient(transport, props, runner)
            .generate(AiCallMeta.scene("test.next.failed"), ImageRequest.of("讲师", "1:1")));
        assertEquals(1, requests.size()); assertFalse(failure.getMessage().contains("sensitive signed"));
    }
    @Test void authenticatedRedirectIsRejectedWithoutForwardingBearer() {
        routes.put("/v1/images/generations", exchange -> {
            exchange.getResponseHeaders().add("Location", base() + "/redirected"); exchange.sendResponseHeaders(302, -1); exchange.close();
        });
        json("/redirected", 200, "{\"data\":[]}");
        assertThrows(AiApiException.class, () -> new OpenAiImageClient(transport, props, runner)
            .generate(AiCallMeta.scene("test.next.redirect"), ImageRequest.of("讲师", "1:1")));
        assertEquals(1, requests.size());
    }
    @Test void unapprovedDownloadSchemesAndHostsAreRejectedWithoutRequests() {
        for (String url : new String[]{"file:///etc/passwd", "http://169.254.169.254/latest", "https://api.openai-next.com.attacker.invalid/image", "https://user:pass@api.openai-next.com/image"}) {
            assertThrows(AiApiException.class, () -> transport.download(url));
        }
        assertTrue(requests.isEmpty());
    }
}
