package com.example.bff.upstream;

import com.example.bff.upstream.dto.AuthStateDto;
import com.example.bff.upstream.dto.CustomerAuthDto;
import com.example.bff.upstream.dto.CustomerDto;
import com.example.bff.upstream.dto.CustomerPageDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class CustomerClient {

    private final UpstreamHttpClient http;
    private final String token;

    public CustomerClient(
            UpstreamHttpClientFactory factory,
            @Value("${app.upstream.customer.base-url:http://localhost:8085}") String baseUrl,
            @Value("${app.upstream.customer.token:local-dev-token}") String token
    ) {
        this.http = factory.create("customer-service", baseUrl);
        this.token = token;
    }

    public CustomerDto getById(UUID customerId) {
        UpstreamHttpClient.Response response = http.get(
                "/v1/customers/" + customerId,
                Map.of(),
                authHeaders()
        );
        return http.read(http.requireBody(response), CustomerDto.class);
    }

    public CustomerDto getByEmail(String email) {
        UpstreamHttpClient.Response response = http.get(
                "/v1/customers/by-email",
                Map.of("email", email),
                authHeaders()
        );
        return http.read(http.requireBody(response), CustomerDto.class);
    }

    public CustomerDto create(Object body) {
        UpstreamHttpClient.Response response = http.post(
                "/v1/customers",
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), CustomerDto.class);
    }

    public CustomerDto update(UUID customerId, Object body) {
        UpstreamHttpClient.Response response = http.put(
                "/v1/customers/" + customerId,
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), CustomerDto.class);
    }

    public CustomerPageDto list(int page, int size) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("page", page);
        query.put("size", size);
        UpstreamHttpClient.Response response = http.get(
                "/v1/customers",
                query,
                authHeaders()
        );
        return http.read(http.requireBody(response), CustomerPageDto.class);
    }

    public CustomerAuthDto authenticate(String email, String password) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", password);
        UpstreamHttpClient.Response response = http.post(
                "/v1/customers/authenticate",
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), CustomerAuthDto.class);
    }

    public void changePassword(UUID customerId, String currentPassword, String newPassword) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("currentPassword", currentPassword);
        body.put("newPassword", newPassword);
        UpstreamHttpClient.Response response = http.put(
                "/v1/customers/" + customerId + "/password",
                Map.of(),
                authHeaders(),
                body
        );
        http.requireBody(response);
    }

    public void createAuthSession(
            UUID customerId,
            UUID sessionId,
            UUID tokenId,
            long authVersion,
            Instant expiresAt
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("sessionId", sessionId);
        body.put("tokenId", tokenId);
        body.put("authVersion", authVersion);
        body.put("expiresAt", expiresAt.toString());
        UpstreamHttpClient.Response response = http.post(
                "/v1/customers/auth-sessions",
                Map.of(),
                authHeaders(),
                body
        );
        http.requireBody(response);
    }

    public CustomerAuthDto rotateAuthSession(
            UUID customerId,
            UUID sessionId,
            UUID oldTokenId,
            UUID newTokenId,
            long authVersion,
            Instant newExpiresAt
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("sessionId", sessionId);
        body.put("oldTokenId", oldTokenId);
        body.put("newTokenId", newTokenId);
        body.put("authVersion", authVersion);
        body.put("newExpiresAt", newExpiresAt.toString());
        UpstreamHttpClient.Response response = http.post(
                "/v1/customers/auth-sessions/rotate",
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), CustomerAuthDto.class);
    }

    public void revokeAuthSession(UUID customerId, UUID sessionId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("sessionId", sessionId);
        UpstreamHttpClient.Response response = http.post(
                "/v1/customers/auth-sessions/revoke",
                Map.of(),
                authHeaders(),
                body
        );
        http.requireBody(response);
    }

    public boolean isAuthStateActive(UUID customerId, UUID sessionId, long authVersion) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("sessionId", sessionId);
        body.put("authVersion", authVersion);
        UpstreamHttpClient.Response response = http.post(
                "/v1/customers/auth-state",
                Map.of(),
                authHeaders(),
                body
        );
        AuthStateDto state = http.read(http.requireBody(response), AuthStateDto.class);
        return state.active();
    }

    private Map<String, String> authHeaders() {
        return Map.of("Authorization", "Bearer " + token);
    }
}
