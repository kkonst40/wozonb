package com.example.bff.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public final class StubHttpServer implements AutoCloseable {

    public record Request(
            String method,
            String path,
            Map<String, String> query,
            String rawQuery,
            Map<String, String> headers,
            String body
    ) {
        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }
    }

    public record Response(int status, String body, Map<String, String> headers) {
        public Response(int status, String body) {
            this(status, body, Map.of());
        }

        public static Response ok(String body) {
            return new Response(200, body);
        }

        public static Response created(String body) {
            return new Response(201, body);
        }

        public static Response bytes(int status, String body, String contentType, Map<String, String> headers) {
            return new Response(status, body, headersWithContentType(contentType, headers));
        }

        private static Map<String, String> headersWithContentType(
                String contentType,
                Map<String, String> headers
        ) {
            Map<String, String> result = new LinkedHashMap<>();
            if (contentType != null) {
                result.put("Content-Type", contentType);
            }
            if (headers != null) {
                result.putAll(headers);
            }
            return result;
        }
    }

    @FunctionalInterface
    public interface Handler {
        Response handle(Request request);
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private volatile Handler handler = request -> new Response(
            500,
            "{\"code\":\"stub_not_configured\",\"detail\":\"No stub configured\"}"
    );

    private StubHttpServer() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext("/", this::handleExchange);
        this.server.start();
    }

    public static StubHttpServer start() {
        try {
            return new StubHttpServer();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    public void handle(Handler handler) {
        this.handler = handler;
    }

    public void reset() {
        requests.clear();
        handler = request -> new Response(
                500,
                "{\"code\":\"stub_not_configured\",\"detail\":\"No stub configured for "
                        + request.method() + " " + request.path() + "\"}"
        );
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    public Request lastRequest() {
        if (requests.isEmpty()) {
            throw new IllegalStateException("No requests received");
        }
        return requests.getLast();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handleExchange(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> headers = new LinkedHashMap<>();
        exchange.getRequestHeaders().forEach((name, values) -> headers.put(
                name.toLowerCase(Locale.ROOT),
                values.isEmpty() ? "" : values.getFirst()
        ));
        String rawQuery = exchange.getRequestURI().getRawQuery();
        Request request = new Request(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                parseQuery(rawQuery),
                rawQuery == null ? "" : rawQuery,
                headers,
                body
        );
        requests.add(request);
        Response response;
        try {
            response = handler.handle(request);
        } catch (RuntimeException exception) {
            response = new Response(
                    500,
                    "{\"code\":\"stub_error\",\"detail\":\"Stub failed\"}"
            );
        }
        byte[] bytes = response.body() == null
                ? new byte[0]
                : response.body().getBytes(StandardCharsets.UTF_8);
        response.headers().forEach(exchange.getResponseHeaders()::set);
        if (response.headers().keySet().stream().noneMatch("Content-Type"::equalsIgnoreCase)) {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
        }
        if (response.status() == 204) {
            exchange.sendResponseHeaders(204, -1);
        } else {
            exchange.sendResponseHeaders(response.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> query = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return query;
        }
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            String key = separator >= 0 ? pair.substring(0, separator) : pair;
            String value = separator >= 0 ? pair.substring(separator + 1) : "";
            query.put(
                    URLDecoder.decode(key, StandardCharsets.UTF_8),
                    URLDecoder.decode(value, StandardCharsets.UTF_8)
            );
        }
        return query;
    }
}
