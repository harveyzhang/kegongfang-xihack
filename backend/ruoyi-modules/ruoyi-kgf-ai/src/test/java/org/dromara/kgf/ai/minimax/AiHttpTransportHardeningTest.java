package org.dromara.kgf.ai.minimax;

import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 传输层加固：总时限（含响应体停住）、大小上限、下载重试。 */
@Tag("dev")
class AiHttpTransportHardeningTest extends ClientTestSupport {

    private static final String OCTET = "application/octet-stream";

    @Test
    void aDownloadBodyThatStallsAfterTheHeadersTimesOutWithinTheDeadline() {
        props.setDownloadTimeoutSeconds(1);
        props.setMaxRetries(0);
        stub.on("/files/slow.bin", Reply.stalled(new byte[400], OCTET, 8000));

        long start = System.nanoTime();
        AiApiException e = assertThrows(AiApiException.class, () -> transport.download(stub.baseUrl() + "/files/slow.bin"));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertEquals("TIMEOUT", e.getCode());
        assertTrue(e.isRetryable());
        assertTrue(elapsedMs < 4000, "总时限 1 秒，实际等了 " + elapsedMs + " 毫秒");
    }

    @Test
    void anApiResponseBodyThatStallsAlsoTimesOutInsteadOfHanging() {
        props.setRequestTimeoutSeconds(1);
        props.setMaxRetries(0);
        stub.on("/v1/echo", Reply.stalled("{\"base_resp\":{\"status_code\":0},\"pad\":\"xxxxxxxxxxxxxxxxxxxxxxxxxxxx\"}"
            .getBytes(StandardCharsets.UTF_8), "application/json", 8000));

        long start = System.nanoTime();
        AiApiException e = assertThrows(AiApiException.class, () -> transport.postJson(Capability.CHAT, "/v1/echo", Map.of()));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertEquals("TIMEOUT", e.getCode());
        assertTrue(elapsedMs < 4000, "总时限 1 秒，实际等了 " + elapsedMs + " 毫秒");
    }

    @Test
    void aStalledDownloadIsRetriedAndTheSecondAttemptCanSucceed() {
        props.setDownloadTimeoutSeconds(1);
        props.setMaxRetries(1);
        stub.on("/files/a.bin", Reply.stalled(new byte[200], OCTET, 8000), Reply.bytes(new byte[]{9, 8, 7}, OCTET));

        assertArrayEquals(new byte[]{9, 8, 7}, transport.download(stub.baseUrl() + "/files/a.bin"));
        assertEquals(2, stub.requests().size());
    }

    @Test
    void downloadRetriesAnIdempotentGetOnServerErrorAndThenSucceeds() {
        props.setMaxRetries(1);
        stub.on("/files/a.bin", Reply.json(500, "{}"), Reply.bytes(new byte[]{1, 2, 3}, OCTET));

        assertArrayEquals(new byte[]{1, 2, 3}, transport.download(stub.baseUrl() + "/files/a.bin"));
        assertEquals(2, stub.requests().size());
        assertTrue(stub.requests().stream().allMatch(r -> "GET".equals(r.method()) && r.authorization() == null));
    }

    @Test
    void downloadGivesUpAfterTheConfiguredRetriesAndNotFoundIsNotRetried() {
        props.setMaxRetries(1);
        stub.on("/files/busy.bin", Reply.json(503, "{}"));
        AiApiException busy = assertThrows(AiApiException.class, () -> transport.download(stub.baseUrl() + "/files/busy.bin"));
        assertEquals("DOWNLOAD_503", busy.getCode());
        assertTrue(busy.isRetryable());
        assertEquals(2, stub.requests().size());

        stub.on("/files/missing.bin", Reply.json(404, "{}"));
        AiApiException missing = assertThrows(AiApiException.class, () -> transport.download(stub.baseUrl() + "/files/missing.bin"));
        assertEquals("DOWNLOAD_404", missing.getCode());
        assertFalse(missing.isRetryable());
        assertEquals(3, stub.requests().size(), "404 只请求一次");
    }

    @Test
    void aBodyLargerThanTheCapIsRefusedFromTheContentLengthWithoutRetrying() {
        props.setMaxDownloadBytes(100);
        stub.on("/files/big.bin", Reply.bytes(new byte[1000], OCTET));

        AiApiException e = assertThrows(AiApiException.class, () -> transport.download(stub.baseUrl() + "/files/big.bin"));

        assertEquals("TOO_LARGE", e.getCode());
        assertFalse(e.isRetryable());
        assertEquals(1, stub.requests().size());
    }

    @Test
    void aChunkedBodyWithoutContentLengthIsCutOffOnceItPassesTheCap() {
        props.setMaxDownloadBytes(100);
        byte[] big = new byte[5000];
        Arrays.fill(big, (byte) 1);
        stub.on("/files/stream.bin", Reply.chunked(big, OCTET));

        AiApiException e = assertThrows(AiApiException.class, () -> transport.download(stub.baseUrl() + "/files/stream.bin"));

        assertEquals("TOO_LARGE", e.getCode());
        assertEquals(1, stub.requests().size());
    }

    @Test
    void aBodyExactlyAtTheCapIsAccepted() {
        props.setMaxDownloadBytes(10);
        byte[] exact = new byte[10];
        Arrays.fill(exact, (byte) 5);
        stub.on("/files/exact.bin", Reply.chunked(exact, OCTET));
        assertArrayEquals(exact, transport.download(stub.baseUrl() + "/files/exact.bin"));
    }

    @Test
    void jsonDownloadsUseTheSmallerJsonCap() {
        props.setMaxJsonDownloadBytes(20);
        stub.on("/files/big.json", Reply.json(200, "[{\"text\":\"" + "x".repeat(200) + "\"}]"));
        AiApiException e = assertThrows(AiApiException.class, () -> transport.downloadJson(stub.baseUrl() + "/files/big.json"));
        assertEquals("TOO_LARGE", e.getCode());
    }

    @Test
    void anOversizedApiResponseFailsInsteadOfBeingBufferedWholeIntoMemory() {
        props.setMaxResponseBytes(50);
        stub.on("/v1/echo", Reply.json(200, "{\"base_resp\":{\"status_code\":0},\"data\":\"" + "y".repeat(500) + "\"}"));

        AiApiException e = assertThrows(AiApiException.class, () -> transport.postJson(Capability.CHAT, "/v1/echo", Map.of()));

        assertEquals("TOO_LARGE", e.getCode());
        assertEquals(1, stub.requests().size(), "超限不是歧义失败，不重试");
    }

    @Test
    void theDefaultsAreSaneForMiniMax() {
        MiniMaxProperties defaults = new MiniMaxProperties();
        assertEquals(120, defaults.getDownloadTimeoutSeconds());
        assertEquals(300L * 1024 * 1024, defaults.getMaxDownloadBytes());
        assertEquals(5L * 1024 * 1024, defaults.getMaxJsonDownloadBytes());
        assertEquals(64L * 1024 * 1024, defaults.getMaxResponseBytes());
    }
}
