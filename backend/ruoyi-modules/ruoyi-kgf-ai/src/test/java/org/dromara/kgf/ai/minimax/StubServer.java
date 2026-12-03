package org.dromara.kgf.ai.minimax;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本地 HTTP 桩：按路径依次返回预设响应（队列只剩一个时重复返回它），并记录收到的请求。
 */
final class StubServer implements AutoCloseable {

    /**
     * stallMillis 大于 0：先发响应头和前一半响应体，停住这么久再发剩下的（模拟响应体停住不动）；
     * chunked 为 true：不带 Content-Length，分块传输（模拟事先不知道大小的响应体）。
     */
    record Reply(int status, byte[] body, String contentType, long stallMillis, boolean chunked) {

        Reply(int status, byte[] body, String contentType) {
            this(status, body, contentType, 0, false);
        }

        static Reply json(int status, String json) {
            return new Reply(status, json.getBytes(StandardCharsets.UTF_8), "application/json");
        }

        static Reply bytes(byte[] body, String contentType) {
            return new Reply(200, body, contentType);
        }

        static Reply stalled(byte[] body, String contentType, long stallMillis) {
            return new Reply(200, body, contentType, stallMillis, false);
        }

        static Reply chunked(byte[] body, String contentType) {
            return new Reply(200, body, contentType, 0, true);
        }
    }

    record Request(String method, String path, String query, String rawQuery, Headers headers, String body) {

        String header(String name) {
            return headers.getFirst(name);
        }

        String authorization() {
            return header("Authorization");
        }
    }

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "stub-server");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, Deque<Reply>> routes = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();

    private StubServer(HttpServer server) {
        this.server = server;
    }

    static StubServer start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        StubServer stub = new StubServer(server);
        server.createContext("/", stub::handle);
        server.setExecutor(stub.executor);
        server.start();
        return stub;
    }

    StubServer on(String path, Reply... replies) {
        routes.computeIfAbsent(path, key -> new ConcurrentLinkedDeque<>()).addAll(List.of(replies));
        return this;
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    List<Request> requests() {
        return requests;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = exchange.getRequestURI().getPath();
        requests.add(new Request(exchange.getRequestMethod(), path, exchange.getRequestURI().getQuery(),
            exchange.getRequestURI().getRawQuery(), new Headers(exchange.getRequestHeaders()), body));
        Deque<Reply> queue = routes.get(path);
        Reply reply;
        if (queue == null || queue.isEmpty()) {
            reply = Reply.json(404, "{\"error\":{\"message\":\"no stub for " + path + "\"}}");
        } else {
            reply = queue.size() > 1 ? queue.poll() : queue.peek();
        }
        exchange.getResponseHeaders().set("Content-Type", reply.contentType());
        exchange.getResponseHeaders().set("Trace-Id", "trace-test");
        exchange.sendResponseHeaders(reply.status(),
            reply.chunked() ? 0 : reply.body().length == 0 ? -1 : reply.body().length);
        try (OutputStream out = exchange.getResponseBody()) {
            if (reply.stallMillis() > 0) {
                int half = reply.body().length / 2;
                out.write(reply.body(), 0, half);
                out.flush();
                try {
                    Thread.sleep(reply.stallMillis());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                out.write(reply.body(), half, reply.body().length - half);
            } else {
                out.write(reply.body());
            }
        } catch (IOException e) {
            // 客户端已放弃（超时取消）：对停住的响应是预期情况
            if (reply.stallMillis() <= 0) {
                throw e;
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
