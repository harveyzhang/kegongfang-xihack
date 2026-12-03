package org.dromara.kgf.ai.minimax;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.run.AiCallRunner;
import static org.mockito.Mockito.mock;
import static org.junit.jupiter.api.Assertions.*;

@Tag("dev")
class MiniMaxStreamingClientTest {
    @Test void redirectsAreRejectedWithoutForwardingBearer() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var redirected = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + server.getAddress().getPort() + "/redirected");
            exchange.sendResponseHeaders(302, -1); exchange.close();
        });
        server.createContext("/redirected", exchange -> { redirected.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.start();
        try {
            var props = new MiniMaxProperties(); props.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort()); props.setApiKey("fixture-key");
            var client = new MiniMaxStreamingClient(props, mock(AiCallRunner.class));
            assertThrows(AiApiException.class, () -> client.exchange(ChatRequest.of(ChatMessage.user("hello")), value -> fail(), () -> false));
            assertEquals(0, redirected.get());
        } finally { server.stop(0); }
    }
    @Test void stalledBodyIsClosedAtDeadline() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream"); exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(": heartbeat\n\n".getBytes(StandardCharsets.UTF_8)); exchange.getResponseBody().flush();
            try { Thread.sleep(5000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            exchange.close();
        });
        server.start();
        try {
            var props = new MiniMaxProperties(); props.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort()); props.setApiKey("fixture-key"); props.setRequestTimeoutSeconds(1);
            var client = new MiniMaxStreamingClient(props, mock(AiCallRunner.class));
            assertTimeoutPreemptively(Duration.ofSeconds(4), () -> assertThrows(AiApiException.class,
                () -> client.exchange(ChatRequest.of(ChatMessage.user("hello")), value -> fail(), () -> false)));
        } finally { server.stop(0); }
    }
    private ByteArrayInputStream stream(String text) { return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)); }
    @Test void emitsActualDeltasAndUsageWhileHidingThinkingAndInternalAnchors() throws Exception {
        String data = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"private\",\"content\":\"你好[P\"}}]}\n\n"
            + "data: {\"choices\":[{\"delta\":{\"content\":\"12]。<thi\"}}]}\n\n"
            + "data: {\"choices\":[{\"delta\":{\"content\":\"nk>secret</think>请听讲\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":4,\"completion_tokens\":8}}\n\n"
            + "data: [DONE]\n\n";
        var deltas = new ArrayList<String>();
        var result = MiniMaxStreamingClient.read(stream(data), deltas::add, () -> false);
        assertEquals("你好。请听讲", String.join("", deltas));
        assertTrue(deltas.size() > 1);
        assertEquals(8, result.completionTokens());
    }
    @Test void truncatedConnectionPreservesDeliveredTextAndDoesNotRetry() {
        var deltas = new ArrayList<String>();
        assertThrows(AiApiException.class, () -> MiniMaxStreamingClient.read(stream("data: {\"choices\":[{\"delta\":{\"content\":\"已回答部分\"}}]}\n\n"), deltas::add, () -> false));
        assertEquals("已回答部分", String.join("", deltas));
    }
    @Test void cancellationAndOversizedEventStopReading() {
        assertThrows(AiApiException.class, () -> MiniMaxStreamingClient.read(stream("anything"), value -> fail(), () -> true));
        assertThrows(AiApiException.class, () -> MiniMaxStreamingClient.read(stream("data: " + "x".repeat(70000)), value -> fail(), () -> false));
    }
    @Test void cancellationAfterFirstDeltaStopsSubsequentDelivery() {
        var stop = new AtomicBoolean();
        var pieces = new ArrayList<String>();
        String event = "data: {\"choices\":[{\"delta\":{\"content\":\"hello\"}}]}\n\n";
        assertThrows(AiApiException.class, () -> MiniMaxStreamingClient.read(stream(event + event), piece -> { pieces.add(piece); stop.set(true); }, stop::get));
        assertEquals(1, pieces.size());
    }
}
