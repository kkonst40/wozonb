package com.example.bff.upstream;

import com.example.bff.upstream.dto.NotificationDto;
import com.example.bff.upstream.dto.NotificationPageDto;
import com.example.bff.upstream.dto.ReadAllResponseDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class NotificationClient {

    private final UpstreamHttpClient http;

    public NotificationClient(
            UpstreamHttpClientFactory factory,
            @Value("${app.upstream.notification.base-url:http://localhost:8083}") String baseUrl
    ) {
        this.http = factory.create("notification-service", baseUrl);
    }

    public NotificationPageDto list(
            UUID customerId,
            UUID orderId,
            String type,
            String status,
            Boolean unread,
            int page,
            int size
    ) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("page", page);
        query.put("size", size);
        if (customerId != null) {
            query.put("customerId", customerId);
        }
        if (orderId != null) {
            query.put("orderId", orderId);
        }
        if (type != null) {
            query.put("type", type);
        }
        if (status != null) {
            query.put("status", status);
        }
        if (unread != null) {
            query.put("unread", unread);
        }
        UpstreamHttpClient.Response response = http.get("/api/notifications", query, Map.of());
        return http.read(http.requireBody(response), NotificationPageDto.class);
    }

    public NotificationDto get(UUID notificationId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/notifications/" + notificationId,
                Map.of(),
                Map.of()
        );
        return http.read(http.requireBody(response), NotificationDto.class);
    }

    public NotificationDto markRead(UUID notificationId, UUID customerId) {
        UpstreamHttpClient.Response response = http.post(
                "/api/notifications/" + notificationId + "/read",
                Map.of("customerId", customerId),
                Map.of(),
                null
        );
        return http.read(http.requireBody(response), NotificationDto.class);
    }

    public ReadAllResponseDto markAllRead(UUID customerId) {
        UpstreamHttpClient.Response response = http.post(
                "/api/notifications/read-all",
                Map.of("customerId", customerId),
                Map.of(),
                null
        );
        return http.read(http.requireBody(response), ReadAllResponseDto.class);
    }
}
