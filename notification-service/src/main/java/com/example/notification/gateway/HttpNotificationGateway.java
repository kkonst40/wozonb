package com.example.notification.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

@Component("httpNotificationGateway")
public class HttpNotificationGateway implements NotificationGateway {

    private static final String NOTIFICATIONS_PATH = "/v1/notifications";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final URI notificationsUri;
    private final String token;
    private final Duration requestTimeout;

    public HttpNotificationGateway(
            JsonMapper jsonMapper,
            @Value("${app.gateway.base-url:http://localhost:8084}") String baseUrl,
            @Value("${app.gateway.token:local-dev-token}") String token,
            @Value("${app.gateway.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.gateway.request-timeout:6s}") Duration requestTimeout
    ) {
        if (connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid notification gateway HTTP timeouts");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Notification gateway base URL must not be blank");
        }
        this.jsonMapper = jsonMapper;
        this.token = token;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        this.notificationsUri = URI.create(stripTrailingSlash(baseUrl) + NOTIFICATIONS_PATH);
    }

    @Override
    public NotificationDeliveryResult send(NotificationMessage message, String idempotencyKey) {
        HttpRequest request = HttpRequest.newBuilder(notificationsUri)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header(AUTHORIZATION_HEADER, "Bearer " + token)
                .header(IDEMPOTENCY_HEADER, idempotencyKey)
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(serialize(message)))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TransientNotificationException("Notification gateway request was interrupted", exception);
        } catch (IOException exception) {
            throw new TransientNotificationException(
                    "Notification gateway I/O error: " + exception.getMessage(),
                    exception
            );
        }

        int status = response.statusCode();
        if (status == 202) {
            return NotificationDeliveryResult.ACCEPTED;
        }
        if (status == 200 || status == 204) {
            return explicitDeliveryResult(response.body());
        }
        if (status == 408 || status == 425 || status == 429 || status >= 500) {
            throw new TransientNotificationException(errorMessage(status, response.body()));
        }
        if (status >= 400) {
            throw new PermanentNotificationException(errorMessage(status, response.body()));
        }
        throw new PermanentNotificationException(
                "Unexpected notification gateway HTTP status " + status
        );
    }

    private NotificationDeliveryResult explicitDeliveryResult(String body) {
        if (body == null || body.isBlank()) {
            return NotificationDeliveryResult.ACCEPTED;
        }
        try {
            var root = jsonMapper.readTree(body);
            if (root != null && root.isObject()) {
                String status = root.path("status").asString("");
                if ("SENT".equalsIgnoreCase(status) || "DELIVERED".equalsIgnoreCase(status)) {
                    return NotificationDeliveryResult.DELIVERED;
                }
            }
        } catch (JacksonException ignored) {
            // A successful HTTP response without an explicit delivery state means accepted only.
        }
        return NotificationDeliveryResult.ACCEPTED;
    }

    private String serialize(NotificationMessage message) {
        try {
            return jsonMapper.writeValueAsString(new NotificationRequest(
                    message.notificationId(),
                    message.orderId(),
                    message.customerId(),
                    message.channel().name(),
                    message.type().name(),
                    message.recipient(),
                    message.subject(),
                    message.body()
            ));
        } catch (JacksonException exception) {
            throw new PermanentNotificationException("Could not serialize notification gateway request", exception);
        }
    }

    private String errorMessage(int httpStatus, String body) {
        if (body == null || body.isBlank()) {
            return "Notification gateway error HTTP " + httpStatus;
        }
        return "Notification gateway error HTTP " + httpStatus + ": " + body;
    }

    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;
    }

    private record NotificationRequest(
            UUID notificationId,
            UUID orderId,
            UUID customerId,
            String channel,
            String type,
            String recipient,
            String subject,
            String body
    ) {
    }
}
