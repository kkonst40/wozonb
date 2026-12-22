package com.example.bff.upstream;

import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class UpstreamHttpClient {

    public record Response(int status, String body) {
    }

    private final String upstream;
    private final String baseUrl;
    private final JsonMapper jsonMapper;
    private final MeterRegistry meterRegistry;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public UpstreamHttpClient(
            JsonMapper jsonMapper,
            MeterRegistry meterRegistry,
            String upstream,
            String baseUrl,
            Duration connectTimeout,
            Duration requestTimeout
    ) {
        if (upstream == null || upstream.isBlank()) {
            throw new IllegalArgumentException("Upstream name must not be blank");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Base URL must not be blank for " + upstream);
        }
        if (connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout == null || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid HTTP timeouts for " + upstream);
        }
        this.upstream = upstream;
        this.baseUrl = stripTrailingSlash(baseUrl.trim());
        this.jsonMapper = jsonMapper;
        this.meterRegistry = meterRegistry;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
    }

    public String upstream() {
        return upstream;
    }

    public Response get(String path, Map<String, ?> query, Map<String, String> headers) {
        return exchange("GET", path, query, headers, null);
    }

    public Response post(String path, Map<String, ?> query, Map<String, String> headers, Object body) {
        return exchange("POST", path, query, headers, body);
    }

    public Response put(String path, Map<String, ?> query, Map<String, String> headers, Object body) {
        return exchange("PUT", path, query, headers, body);
    }

    public Response delete(String path, Map<String, ?> query, Map<String, String> headers) {
        return exchange("DELETE", path, query, headers, null);
    }

    public String requireBody(Response response) {
        if (response.status() >= 200 && response.status() < 300) {
            meterRegistry.counter(
                    "bff.upstream.requests",
                    "upstream", upstream,
                    "result", "success"
            ).increment();
            return response.body() == null ? "" : response.body();
        }

        if (response.status() >= 500) {
            meterRegistry.counter(
                    "bff.upstream.requests",
                    "upstream", upstream,
                    "result", "server_error"
            ).increment();
            throw UpstreamFailureException.upstreamError(upstream, response.status());
        }

        meterRegistry.counter(
                "bff.upstream.requests",
                "upstream", upstream,
                "result", "client_error"
        ).increment();

        JsonNode error = tryParse(response.body());
        String code = text(error, "code");
        if (code == null) {
            code = text(error, "error");
        }
        String detail = text(error, "detail");
        if (detail == null) {
            detail = text(error, "message");
        }
        if (detail == null) {
            detail = text(error, "title");
        }
        if (code == null) {
            code = switch (response.status()) {
                case 400 -> "validation_error";
                case 401 -> "unauthorized";
                case 403 -> "forbidden";
                case 404 -> "not_found";
                case 409 -> "conflict";
                default -> "upstream_error";
            };
        }
        if (detail == null) {
            detail = "Upstream request failed with HTTP " + response.status();
        }
        throw new UpstreamHttpException(response.status(), code, detail, upstream);
    }

    public <T> T read(String body, Class<T> type) {
        if (body == null || body.isBlank()) {
            throw UpstreamFailureException.invalidResponse(upstream);
        }
        try {
            return jsonMapper.readValue(body, type);
        } catch (RuntimeException exception) {
            throw UpstreamFailureException.invalidResponse(upstream);
        }
    }

    public JsonNode readTree(String body) {
        if (body == null || body.isBlank()) {
            throw UpstreamFailureException.invalidResponse(upstream);
        }
        try {
            JsonNode node = jsonMapper.readTree(body);
            if (node == null) {
                throw UpstreamFailureException.invalidResponse(upstream);
            }
            return node;
        } catch (RuntimeException exception) {
            throw UpstreamFailureException.invalidResponse(upstream);
        }
    }

    private Response exchange(
            String method,
            String path,
            Map<String, ?> query,
            Map<String, String> headers,
            Object body
    ) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path, query))
                .timeout(requestTimeout);

        Map<String, String> effectiveHeaders = new LinkedHashMap<>();
        effectiveHeaders.put("Accept", "application/json");
        effectiveHeaders.put("X-Request-Id", UUID.randomUUID().toString());
        if (headers != null) {
            headers.forEach((key, value) -> {
                if (key != null && value != null) {
                    effectiveHeaders.put(key, value);
                }
            });
        }

        String serialized = null;
        if (body != null) {
            try {
                serialized = jsonMapper.writeValueAsString(body);
            } catch (JacksonException exception) {
                throw new IllegalStateException("Could not serialize upstream request", exception);
            }
            if (effectiveHeaders.keySet().stream().noneMatch("Content-Type"::equalsIgnoreCase)) {
                effectiveHeaders.put("Content-Type", "application/json");
            }
        }
        effectiveHeaders.forEach(builder::header);

        HttpRequest.BodyPublisher publisher = serialized == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(serialized, StandardCharsets.UTF_8);
        HttpRequest request = builder.method(method, publisher).build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException exception) {
            meterRegistry.counter(
                    "bff.upstream.requests",
                    "upstream", upstream,
                    "result", "timeout"
            ).increment();
            throw UpstreamFailureException.timeout(upstream);
        } catch (IOException exception) {
            meterRegistry.counter(
                    "bff.upstream.requests",
                    "upstream", upstream,
                    "result", "unavailable"
            ).increment();
            throw UpstreamFailureException.unavailable(upstream);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            meterRegistry.counter(
                    "bff.upstream.requests",
                    "upstream", upstream,
                    "result", "unavailable"
            ).increment();
            throw UpstreamFailureException.unavailable(upstream);
        }
        return new Response(response.statusCode(), response.body());
    }

    private URI uri(String path, Map<String, ?> query) {
        StringBuilder target = new StringBuilder(baseUrl).append(path);
        if (query != null && !query.isEmpty()) {
            char separator = '?';
            for (Map.Entry<String, ?> entry : query.entrySet()) {
                if (entry.getValue() == null) {
                    continue;
                }
                target.append(separator)
                        .append(encodeQueryComponent(entry.getKey()))
                        .append('=')
                        .append(encodeQueryComponent(String.valueOf(entry.getValue())));
                separator = '&';
            }
        }
        return URI.create(target.toString());
    }

    private static String encodeQueryComponent(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        StringBuilder encoded = new StringBuilder(bytes.length);
        for (byte current : bytes) {
            int unsigned = current & 0xFF;
            if (isUnreserved(unsigned)) {
                encoded.append((char) unsigned);
            } else {
                encoded.append('%')
                        .append(Character.toUpperCase(Character.forDigit(unsigned >> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(unsigned & 0x0F, 16)));
            }
        }
        return encoded.toString();
    }

    private static boolean isUnreserved(int value) {
        return (value >= 'A' && value <= 'Z')
                || (value >= 'a' && value <= 'z')
                || (value >= '0' && value <= '9')
                || value == '-'
                || value == '.'
                || value == '_'
                || value == '~';
    }

    private JsonNode tryParse(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return jsonMapper.readTree(body);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private String text(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || !value.isString()) {
            return null;
        }
        String text = value.asString();
        return text == null || text.isBlank() ? null : text;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
