package com.example.bff.upstream;

import com.example.bff.upstream.dto.MediaAssetDto;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class MediaClient {

    public record VariantContent(byte[] content, String contentType, String etag) {
    }

    private static final String UPSTREAM = "media-service";

    private final String baseUrl;
    private final String token;
    private final JsonMapper jsonMapper;
    private final MeterRegistry meterRegistry;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public MediaClient(
            JsonMapper jsonMapper,
            MeterRegistry meterRegistry,
            @Value("${app.upstream.media.base-url:http://localhost:8090}") String baseUrl,
            @Value("${app.upstream.media.token:local-dev-token}") String token,
            @Value("${app.upstream.media.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.upstream.media.request-timeout:20s}") Duration requestTimeout
    ) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Media service base URL must not be blank");
        }
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.token = token == null ? "" : token;
        this.jsonMapper = jsonMapper;
        this.meterRegistry = meterRegistry;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    }

    public MediaAssetDto upload(
            String entityType,
            UUID entityId,
            String filename,
            byte[] content
    ) {
        String boundary = "----BffMediaBoundary" + UUID.randomUUID().toString().replace("-", "");
        byte[] body = multipartBody(boundary, filename, content);
        String query = "entityType=" + encode(entityType) + "&entityId=" + encode(entityId.toString());
        HttpRequest request = HttpRequest.newBuilder(uri("/internal/media?" + query))
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        byte[] response = send(request, "POST");
        return parse(response, MediaAssetDto.class);
    }

    public List<MediaAssetDto> list(String entityType, List<UUID> entityIds) {
        if (entityIds == null || entityIds.isEmpty()) {
            return List.of();
        }
        String ids = entityIds.stream().map(UUID::toString).reduce((a, b) -> a + "," + b).orElse("");
        String query = "entityType=" + encode(entityType) + "&entityIds=" + encode(ids);
        HttpRequest request = HttpRequest.newBuilder(uri("/internal/media?" + query))
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();
        return parseList(send(request, "GET"));
    }

    public List<MediaAssetDto> listEntity(String entityType, UUID entityId) {
        HttpRequest request = HttpRequest.newBuilder(
                        uri("/internal/media/entity/" + encode(entityType) + "/" + entityId)
                )
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();
        return parseList(send(request, "GET"));
    }

    public List<MediaAssetDto> reorder(String entityType, UUID entityId, List<UUID> mediaIds) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("entityType", entityType);
        payload.put("entityId", entityId);
        payload.put("mediaIds", mediaIds);
        String json = jsonMapper.writeValueAsString(payload);
        HttpRequest request = HttpRequest.newBuilder(uri("/internal/media/order"))
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return parseList(send(request, "PUT"));
    }

    public void delete(UUID mediaId, String entityType, UUID entityId) {
        String query = "entityType=" + encode(entityType) + "&entityId=" + encode(entityId.toString());
        HttpRequest request = HttpRequest.newBuilder(uri("/internal/media/" + mediaId + "?" + query))
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .DELETE()
                .build();
        send(request, "DELETE");
    }

    public void deleteEntity(String entityType, UUID entityId) {
        HttpRequest request = HttpRequest.newBuilder(
                        uri("/internal/media/entity/" + encode(entityType) + "/" + entityId)
                )
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .DELETE()
                .build();
        send(request, "DELETE");
    }

    public VariantContent getVariant(UUID mediaId, String variant) {
        HttpRequest request = HttpRequest.newBuilder(
                        uri("/internal/media/" + mediaId + "/variants/" + encode(variant))
                )
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        HttpResponse<byte[]> response = execute(request, "GET");
        requireSuccess(response, response.body());
        String contentType = response.headers().firstValue("Content-Type").orElse("application/octet-stream");
        String etag = response.headers().firstValue("ETag").orElse(null);
        if (etag == null) {
            etag = "\"" + mediaId + "-" + variant + "\"";
        }
        return new VariantContent(response.body(), contentType, etag);
    }

    private byte[] send(HttpRequest request, String methodName) {
        HttpResponse<byte[]> response = execute(request, methodName);
        requireSuccess(response, response.body());
        return response.body() == null ? new byte[0] : response.body();
    }

    private HttpResponse<byte[]> execute(HttpRequest request, String methodName) {
        try {
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            return response;
        } catch (HttpTimeoutException exception) {
            meterRegistry.counter("bff.upstream.requests", "upstream", UPSTREAM, "result", "timeout").increment();
            throw UpstreamFailureException.timeout(UPSTREAM);
        } catch (IOException exception) {
            meterRegistry.counter("bff.upstream.requests", "upstream", UPSTREAM, "result", "unavailable").increment();
            throw UpstreamFailureException.unavailable(UPSTREAM);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            meterRegistry.counter("bff.upstream.requests", "upstream", UPSTREAM, "result", "unavailable").increment();
            throw UpstreamFailureException.unavailable(UPSTREAM);
        }
    }

    private void requireSuccess(HttpResponse<byte[]> response, byte[] body) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            meterRegistry.counter("bff.upstream.requests", "upstream", UPSTREAM, "result", "success").increment();
            return;
        }
        if (status >= 500) {
            meterRegistry.counter("bff.upstream.requests", "upstream", UPSTREAM, "result", "server_error").increment();
            throw UpstreamFailureException.upstreamError(UPSTREAM, status);
        }
        meterRegistry.counter("bff.upstream.requests", "upstream", UPSTREAM, "result", "client_error").increment();
        JsonNode error = tryParse(body);
        String code = text(error, "code");
        String detail = text(error, "detail");
        if (detail == null) {
            detail = text(error, "title");
        }
        if (code == null) {
            code = switch (status) {
                case 400 -> "validation_error";
                case 401 -> "unauthorized";
                case 403 -> "forbidden";
                case 404 -> "not_found";
                case 409 -> "conflict";
                case 413 -> "media_too_large";
                case 415 -> "unsupported_media_type";
                default -> "upstream_error";
            };
        }
        if (detail == null) {
            detail = "Media request failed with HTTP " + status;
        }
        throw new UpstreamHttpException(status, code, detail, UPSTREAM);
    }

    private <T> T parse(byte[] body, Class<T> type) {
        if (body == null || body.length == 0) {
            throw UpstreamFailureException.invalidResponse(UPSTREAM);
        }
        try {
            return jsonMapper.readValue(new String(body, StandardCharsets.UTF_8), type);
        } catch (RuntimeException exception) {
            throw UpstreamFailureException.invalidResponse(UPSTREAM);
        }
    }

    private List<MediaAssetDto> parseList(byte[] body) {
        if (body == null || body.length == 0) {
            return List.of();
        }
        try {
            MediaAssetDto[] items = jsonMapper.readValue(
                    new String(body, StandardCharsets.UTF_8),
                    MediaAssetDto[].class
            );
            return items == null ? List.of() : List.of(items);
        } catch (RuntimeException exception) {
            throw UpstreamFailureException.invalidResponse(UPSTREAM);
        }
    }

    private byte[] multipartBody(String boundary, String filename, byte[] content) {
        String safeFilename = filename == null || filename.isBlank()
                ? "image"
                : filename.replace("\"", "_").replace("\r", "_").replace("\n", "_");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            output.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            output.write(("Content-Disposition: form-data; name=\"file\"; filename=\""
                    + safeFilename + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            output.write("Content-Type: application/octet-stream\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            output.write(content);
            output.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not build multipart body", exception);
        }
    }

    private URI uri(String path) {
        return URI.create(baseUrl + path);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private JsonNode tryParse(byte[] body) {
        if (body == null || body.length == 0) {
            return null;
        }
        try {
            return jsonMapper.readTree(new String(body, StandardCharsets.UTF_8));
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
}
