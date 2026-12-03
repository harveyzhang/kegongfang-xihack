package org.dromara.kgf.ai.minimax;

import com.sun.net.httpserver.HttpServer;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class VoiceCloneClientTest extends ClientTestSupport {

    private static final String VOICE_ID = "KgfVoice001";
    private static final String SUCCESS = "\"base_resp\":{\"status_code\":0}";

    private VoiceCloneClient client() {
        return new VoiceCloneClient(transport);
    }

    @ParameterizedTest
    @CsvSource({"audio/mpeg,mp3,audio/mpeg", "audio/mp4,m4a,audio/mp4", "audio/x-m4a,m4a,audio/mp4",
        "audio/wav,wav,audio/wav", "audio/x-wav,wav,audio/wav"})
    void uploadsOnlyClonePurposeWithFixedFilenameAndSpeechKey(String mime, String extension, String canonicalMime) {
        props.setApiKeys(Map.of("speech", "speech-test-key"));
        stub.on("/v1/files/upload", Reply.json(200,
            "{\"file\":{\"file_id\":\"365182159339614\",\"purpose\":\"voice_clone\"}," + SUCCESS + "}"));

        long fileId = client().uploadCloneAudio(new byte[]{1, 2, 3}, mime);

        assertEquals(365182159339614L, fileId);
        var request = stub.requests().getFirst();
        assertEquals("POST", request.method());
        assertEquals("Bearer speech-test-key", request.authorization());
        assertTrue(request.header("Content-Type").startsWith("multipart/form-data; boundary="));
        assertTrue(request.body().contains("name=\"purpose\"\r\n\r\nvoice_clone\r\n"));
        assertTrue(request.body().contains("name=\"file\"; filename=\"clone-input." + extension + "\""));
        assertTrue(request.body().contains("Content-Type: " + canonicalMime + "\r\n"));
        assertFalse(request.body().contains("prompt_audio"));
    }

    @Test
    void clonesSpecifiedIdWithoutImplicitPreviewOrAdditionalCloudRequest() throws IOException {
        stub.on("/v1/voice_clone", Reply.json(200,
            "{\"input_sensitive\":false,\"input_sensitive_type\":0,\"demo_audio\":\"\"," + SUCCESS + "}"));

        var receipt = client().cloneVoice(42L, VOICE_ID);

        assertEquals(VOICE_ID, receipt.voiceId());
        assertEquals(2, sentBody(0).size());
        assertEquals(42L, sentBody(0).path("file_id").asLong());
        assertEquals(VOICE_ID, sentBody(0).path("voice_id").asText());
        assertEquals("application/json", stub.requests().getFirst().header("Content-Type"));
        assertEquals(1, stub.requests().size());
    }

    @Test
    void acceptsDocumentedObjectFormOfSensitiveResult() {
        stub.on("/v1/voice_clone", Reply.json(200,
            "{\"input_sensitive\":{\"type\":0}," + SUCCESS + "}"));
        assertEquals(VOICE_ID, client().cloneVoice(42L, VOICE_ID).voiceId());
    }

    @Test
    void nonzeroSensitiveTypeCannotBeIgnoredWhenTheBooleanFlagIsFalse() {
        stub.on("/v1/voice_clone", Reply.json(200,
            "{\"input_sensitive\":false,\"input_sensitive_type\":2," + SUCCESS + "}"));
        assertEquals("VOICE_CLONE_REJECTED",
            assertThrows(AiApiException.class, () -> client().cloneVoice(42L, VOICE_ID)).getCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "{\"type\":2}"})
    void sensitiveAudioIsNotReportedAsSuccessfulClone(String sensitive) {
        stub.on("/v1/voice_clone", Reply.json(200,
            "{\"input_sensitive\":" + sensitive + "," + SUCCESS + "}"));
        assertEquals("VOICE_CLONE_REJECTED",
            assertThrows(AiApiException.class, () -> client().cloneVoice(42L, VOICE_ID)).getCode());
    }

    @Test
    void queriesOnlyClonedVoicesAndMatchesTheExactId() throws IOException {
        stub.on("/v1/get_voice", Reply.json(200,
            "{\"voice_cloning\":[{\"voice_id\":\"KgfVoice001-extra\"},{\"voice_id\":\"KgfVoice001\"}]," + SUCCESS + "}"));
        assertTrue(client().isListedClonedVoice(VOICE_ID));
        assertEquals("voice_cloning", sentBody(0).path("voice_type").asText());
        assertEquals(1, sentBody(0).size());
    }

    @Test
    void unlistedVoiceIsNotAnExceptionBecauseNewClonesAreNotListedUntilActivated() {
        stub.on("/v1/get_voice", Reply.json(200,
            "{\"voice_cloning\":[],\"system_voice\":[{\"voice_id\":\"KgfVoice001\"}]," + SUCCESS + "}"));
        assertFalse(client().isListedClonedVoice(VOICE_ID));
    }

    @Test
    void deletesOnlyClonedVoiceAndVerifiesResponseId() throws IOException {
        stub.on("/v1/delete_voice", Reply.json(200, "{\"voice_id\":\"KgfVoice001\"," + SUCCESS + "}"));
        client().deleteClonedVoice(VOICE_ID);
        assertEquals(VOICE_ID, sentBody(0).path("voice_id").asText());
        assertEquals("voice_cloning", sentBody(0).path("voice_type").asText());
    }

    @ParameterizedTest
    @ValueSource(longs = {42L, Long.MAX_VALUE})
    void deletesCloneFileWithJsonPurposeAndExactInt64Receipt(long fileId) throws IOException {
        props.setApiKeys(Map.of("speech", "speech-test-key"));
        stub.on("/v1/files/delete", Reply.json(200, "{\"file_id\":" + fileId + "," + SUCCESS + "}"));

        client().deleteCloneFile(fileId);

        assertEquals(1, stub.requests().size());
        var request = stub.requests().getFirst();
        assertEquals("POST", request.method());
        assertEquals("Bearer speech-test-key", request.authorization());
        assertEquals("application/json", request.header("Content-Type"));
        assertEquals(2, sentBody(0).size());
        assertTrue(sentBody(0).path("file_id").isIntegralNumber());
        assertEquals(fileId, sentBody(0).path("file_id").longValue());
        assertEquals("voice_clone", sentBody(0).path("purpose").asText());
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    void rejectsNonPositiveDeleteFileIdWithoutNetwork(long fileId) {
        assertThrows(IllegalArgumentException.class, () -> client().deleteCloneFile(fileId));
        assertTrue(stub.requests().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "0", "-1", "43", "42.0", "\"42\"", "true", "{}", "[]",
        "9223372036854775808", "18446744073709551658"})
    void rejectsMismatchedOrNonInt64FileDeleteReceipt(String fileId) {
        stub.on("/v1/files/delete", Reply.json(200, "{\"file_id\":" + fileId + "," + SUCCESS + "}"));
        assertEquals("BAD_RESPONSE",
            assertThrows(AiApiException.class, () -> client().deleteCloneFile(42L)).getCode());
        assertEquals(1, stub.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "null", "[]", "{\"file_id\":42}",
        "{\"base_resp\":{\"status_code\":0}}",
        "{\"file_id\":42,\"base_resp\":{\"status_code\":\"0\"}}",
        "{\"file_id\":42,\"base_resp\":{\"status_code\":18446744073709551616}}"})
    void rejectsEmptyOrMalformedFileDeleteAcknowledgements(String body) {
        stub.on("/v1/files/delete", Reply.json(200, body));
        assertEquals("BAD_RESPONSE",
            assertThrows(AiApiException.class, () -> client().deleteCloneFile(42L)).getCode());
        assertEquals(1, stub.requests().size());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"short", "1Voice001", "KgfVoice-", "KgfVoice_", "Kgf Voice01", "KgfVoice01\r\n", "中文Voice001"})
    void rejectsInvalidVoiceIdsBeforeEveryVoiceRequest(String voiceId) {
        assertThrows(IllegalArgumentException.class, () -> client().cloneVoice(42L, voiceId));
        assertThrows(IllegalArgumentException.class, () -> client().isListedClonedVoice(voiceId));
        assertThrows(IllegalArgumentException.class, () -> client().deleteClonedVoice(voiceId));
        assertTrue(stub.requests().isEmpty());
    }

    @Test
    void enforcesVoiceIdLengthBoundaries() {
        stub.on("/v1/voice_clone", Reply.json(200, "{" + SUCCESS + "}"));
        assertEquals("A1234567", client().cloneVoice(1, "A1234567").voiceId());
        assertEquals(256, client().cloneVoice(1, "A".repeat(256)).voiceId().length());
        assertThrows(IllegalArgumentException.class, () -> client().cloneVoice(1, "A".repeat(257)));
        assertEquals(2, stub.requests().size());
    }

    @Test
    void rejectsEmptyOrOversizedAudioAndNonPositiveFileIdsWithoutNetwork() {
        assertThrows(IllegalArgumentException.class, () -> client().uploadCloneAudio(null, "audio/wav"));
        assertThrows(IllegalArgumentException.class, () -> client().uploadCloneAudio(new byte[0], "audio/wav"));
        assertThrows(IllegalArgumentException.class,
            () -> client().uploadCloneAudio(new byte[20_000_001], "audio/wav"));
        assertThrows(IllegalArgumentException.class, () -> client().cloneVoice(0, VOICE_ID));
        assertThrows(IllegalArgumentException.class, () -> client().cloneVoice(-1, VOICE_ID));
        assertTrue(stub.requests().isEmpty());
    }

    @Test
    void acceptsExactAudioSizeLimitAndNumericInt64FileId() {
        stub.on("/v1/files/upload", Reply.json(200,
            "{\"file\":{\"file_id\":9223372036854775807}," + SUCCESS + "}"));
        assertEquals(Long.MAX_VALUE, client().uploadCloneAudio(new byte[20_000_000], "audio/wav"));
        assertEquals(1, stub.requests().size());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"audio/webm", "audio/ogg", "video/mp4", "application/octet-stream", "audio/wav\r\nInjected: yes"})
    void rejectsUnsupportedMimeBeforeUpload(String mime) {
        assertThrows(IllegalArgumentException.class, () -> client().uploadCloneAudio(new byte[]{1}, mime));
        assertTrue(stub.requests().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "0", "-1", "1.5", "\"invalid\"", "9223372036854775808"})
    void rejectsInvalidUploadedFileId(String fileId) {
        stub.on("/v1/files/upload", Reply.json(200,
            "{\"file\":{\"file_id\":" + fileId + "}," + SUCCESS + "}"));
        assertEquals("BAD_RESPONSE", assertThrows(AiApiException.class,
            () -> client().uploadCloneAudio(new byte[]{1}, "audio/wav")).getCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"upload", "clone", "delete", "file-delete"})
    void sideEffectServerFailuresAreClassifiedAndNeverRetried(String operation) {
        props.setMaxRetries(3);
        stub.on(path(operation), Reply.json(503, "{\"error\":{\"message\":\"temporary failure\"}}"));
        AiApiException error = assertThrows(AiApiException.class, () -> mutate(operation));
        assertEquals(503, error.getHttpStatus());
        assertTrue(error.isRetryable());
        assertEquals(1, stub.requests().size());
    }

    @ParameterizedTest
    @CsvSource({"upload,307", "upload,308", "clone,307", "clone,308", "delete,307", "delete,308",
        "file-delete,307", "file-delete,308"})
    void sideEffectsNeverFollowRedirectsToAnotherOrigin(String operation, int status) throws IOException {
        stub.on(path(operation), Reply.json(200,
            "{\"file\":{\"file_id\":42},\"file_id\":42,\"voice_id\":\"KgfVoice001\"," + SUCCESS + "}"));
        AtomicInteger submitted = new AtomicInteger();
        HttpServer redirector = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        redirector.createContext(path(operation), exchange -> {
            exchange.getRequestBody().readAllBytes();
            submitted.incrementAndGet();
            exchange.getResponseHeaders().set("Location", stub.baseUrl() + path(operation));
            byte[] body = "{\"error\":{\"message\":\"redirect\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        redirector.start();
        try {
            props.setBaseUrl("http://127.0.0.1:" + redirector.getAddress().getPort());
            AiApiException error = assertThrows(AiApiException.class, () -> mutate(operation));
            assertEquals(status, error.getHttpStatus());
            assertEquals(1, submitted.get());
            assertTrue(stub.requests().isEmpty(), "不得把请求体或鉴权转发给重定向目标");
        } finally {
            redirector.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"upload", "clone", "delete", "file-delete"})
    void sideEffectTimeoutsKeepUnknownOutcomeClassificationAndAreNeverRetried(String operation) {
        props.setMaxRetries(3);
        props.setRequestTimeoutSeconds(1);
        stub.on(path(operation), Reply.stalled(("{" + SUCCESS + "}").getBytes(StandardCharsets.UTF_8),
            "application/json", 1500));
        AiApiException error = assertThrows(AiApiException.class, () -> mutate(operation));
        assertEquals("TIMEOUT", error.getCode());
        assertEquals(1, stub.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"upload", "clone", "delete", "file-delete"})
    void providerRejectionIsPreservedWithoutResubmission(String operation) {
        stub.on(path(operation), Reply.json(200,
            "{\"base_resp\":{\"status_code\":1000,\"status_msg\":\"provider error\"},\"trace_id\":\"receipt-1\"}"));
        AiApiException error = assertThrows(AiApiException.class, () -> mutate(operation));
        assertEquals("1000", error.getCode());
        assertEquals("receipt-1", error.getTraceId());
        assertEquals(1, stub.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "null", "[]", "{\"base_resp\":{\"status_code\":\"invalid\"}}",
        "{\"base_resp\":{\"status_code\":18446744073709551616}}"})
    void emptyOrMalformedAcknowledgementsAreNotSuccess(String body) {
        stub.on("/v1/voice_clone", Reply.json(200, body));
        assertEquals("BAD_RESPONSE",
            assertThrows(AiApiException.class, () -> client().cloneVoice(42L, VOICE_ID)).getCode());
    }

    @Test
    void rejectsMismatchedOrMissingDeleteIdAndUnexpectedCloneId() {
        stub.on("/v1/delete_voice", Reply.json(200, "{\"voice_id\":\"OtherVoice01\"," + SUCCESS + "}"),
            Reply.json(200, "{" + SUCCESS + "}"));
        assertThrows(AiApiException.class, () -> client().deleteClonedVoice(VOICE_ID));
        assertThrows(AiApiException.class, () -> client().deleteClonedVoice(VOICE_ID));
        stub.on("/v1/voice_clone", Reply.json(200, "{\"voice_id\":\"OtherVoice01\"," + SUCCESS + "}"));
        assertThrows(AiApiException.class, () -> client().cloneVoice(42L, VOICE_ID));
    }

    @Test
    void malformedVoiceListCannotBeMistakenForAnUnlistedVoice() {
        stub.on("/v1/get_voice", Reply.json(200, "{" + SUCCESS + "}"),
            Reply.json(200, "{\"voice_cloning\":[{}]," + SUCCESS + "}"));
        assertThrows(AiApiException.class, () -> client().isListedClonedVoice(VOICE_ID));
        assertThrows(AiApiException.class, () -> client().isListedClonedVoice(VOICE_ID));
    }

    private static String path(String operation) {
        return switch (operation) {
            case "upload" -> "/v1/files/upload";
            case "clone" -> "/v1/voice_clone";
            case "delete" -> "/v1/delete_voice";
            case "file-delete" -> "/v1/files/delete";
            default -> throw new IllegalArgumentException(operation);
        };
    }

    private void mutate(String operation) {
        switch (operation) {
            case "upload" -> client().uploadCloneAudio(new byte[]{1}, "audio/wav");
            case "clone" -> client().cloneVoice(42L, VOICE_ID);
            case "delete" -> client().deleteClonedVoice(VOICE_ID);
            case "file-delete" -> client().deleteCloneFile(42L);
            default -> throw new IllegalArgumentException(operation);
        }
    }
}
