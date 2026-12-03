package org.dromara.kgf.ai.openainext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.AiRunRecorder;
import org.dromara.kgf.ai.run.AiTenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.mockito.Mockito.mock;

abstract class OpenAiNextClientTestSupport {
    protected HttpServer server;
    protected final ObjectMapper json = new ObjectMapper();
    protected OpenAiNextProperties props;
    protected OpenAiNextTransport transport;
    protected AiRunRecorder recorder;
    protected AiCallRunner runner;
    protected record Request(String method, String path, String authorization, String body) { }
    protected final List<Request> requests = new CopyOnWriteArrayList<>();
    protected final Map<String, HttpHandler> routes = new ConcurrentHashMap<>();
    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            var route = routes.get(exchange.getRequestURI().getPath());
            if (route == null) { exchange.sendResponseHeaders(404, -1); exchange.close(); } else route.handle(exchange);
        });
        server.start();
        props = new OpenAiNextProperties(); props.setBaseUrl(base()); props.setApiKey("test-next-key"); props.setRetryBackoffMillis(1);
        recorder = mock(AiRunRecorder.class); runner = new AiCallRunner(recorder, AiTenantContext.fixed("tenant-fixture"));
        transport = new OpenAiNextTransport(props, json);
    }
    @AfterEach void stop() { server.stop(0); }
    protected String base() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    protected void json(String path, int status, String body) { bytes(path, status, body.getBytes(StandardCharsets.UTF_8), "application/json"); }
    protected void bytes(String path, int status, byte[] body, String type) {
        routes.put(path, exchange -> {
            exchange.getResponseHeaders().add("Content-Type", type); exchange.sendResponseHeaders(status, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); } finally { exchange.close(); }
        });
    }
    protected JsonNode body(int index) throws Exception { return json.readTree(requests.get(index).body()); }
}
