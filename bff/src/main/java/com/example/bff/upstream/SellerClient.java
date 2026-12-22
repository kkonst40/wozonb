package com.example.bff.upstream;

import com.example.bff.upstream.dto.AuthStateDto;
import com.example.bff.upstream.dto.SellerAuthDto;
import com.example.bff.upstream.dto.SellerDto;
import com.example.bff.upstream.dto.SellerPageDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class SellerClient {

    private final UpstreamHttpClient http;
    private final String token;

    public SellerClient(
            UpstreamHttpClientFactory factory,
            @Value("${app.upstream.seller.base-url:http://localhost:8089}") String baseUrl,
            @Value("${app.upstream.seller.token:local-dev-token}") String token
    ) {
        this.http = factory.create("seller-service", baseUrl);
        this.token = token;
    }

    public SellerDto getById(UUID sellerId) {
        UpstreamHttpClient.Response response = http.get(
                "/v1/sellers/" + sellerId,
                Map.of(),
                authHeaders()
        );
        return http.read(http.requireBody(response), SellerDto.class);
    }

    public SellerDto getByEmail(String email) {
        UpstreamHttpClient.Response response = http.get(
                "/v1/sellers/by-email",
                Map.of("email", email),
                authHeaders()
        );
        return http.read(http.requireBody(response), SellerDto.class);
    }

    public SellerDto create(Object body) {
        UpstreamHttpClient.Response response = http.post(
                "/v1/sellers",
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), SellerDto.class);
    }

    public SellerDto update(UUID sellerId, Object body) {
        UpstreamHttpClient.Response response = http.put(
                "/v1/sellers/" + sellerId,
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), SellerDto.class);
    }

    public SellerPageDto list(int page, int size) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("page", page);
        query.put("size", size);
        UpstreamHttpClient.Response response = http.get(
                "/v1/sellers",
                query,
                authHeaders()
        );
        return http.read(http.requireBody(response), SellerPageDto.class);
    }

    public SellerAuthDto authenticate(String email, String password) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", password);
        UpstreamHttpClient.Response response = http.post(
                "/v1/sellers/authenticate",
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), SellerAuthDto.class);
    }

    public void changePassword(UUID sellerId, String currentPassword, String newPassword) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("currentPassword", currentPassword);
        body.put("newPassword", newPassword);
        UpstreamHttpClient.Response response = http.put(
                "/v1/sellers/" + sellerId + "/password",
                Map.of(),
                authHeaders(),
                body
        );
        http.requireBody(response);
    }

    public void createAuthSession(
            UUID sellerId,
            UUID sessionId,
            UUID tokenId,
            long authVersion,
            Instant expiresAt
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sellerId", sellerId);
        body.put("sessionId", sessionId);
        body.put("tokenId", tokenId);
        body.put("authVersion", authVersion);
        body.put("expiresAt", expiresAt.toString());
        UpstreamHttpClient.Response response = http.post(
                "/v1/sellers/auth-sessions",
                Map.of(),
                authHeaders(),
                body
        );
        http.requireBody(response);
    }

    public SellerAuthDto rotateAuthSession(
            UUID sellerId,
            UUID sessionId,
            UUID oldTokenId,
            UUID newTokenId,
            long authVersion,
            Instant newExpiresAt
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sellerId", sellerId);
        body.put("sessionId", sessionId);
        body.put("oldTokenId", oldTokenId);
        body.put("newTokenId", newTokenId);
        body.put("authVersion", authVersion);
        body.put("newExpiresAt", newExpiresAt.toString());
        UpstreamHttpClient.Response response = http.post(
                "/v1/sellers/auth-sessions/rotate",
                Map.of(),
                authHeaders(),
                body
        );
        return http.read(http.requireBody(response), SellerAuthDto.class);
    }

    public void revokeAuthSession(UUID sellerId, UUID sessionId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sellerId", sellerId);
        body.put("sessionId", sessionId);
        UpstreamHttpClient.Response response = http.post(
                "/v1/sellers/auth-sessions/revoke",
                Map.of(),
                authHeaders(),
                body
        );
        http.requireBody(response);
    }

    public boolean isAuthStateActive(UUID sellerId, UUID sessionId, long authVersion) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sellerId", sellerId);
        body.put("sessionId", sessionId);
        body.put("authVersion", authVersion);
        UpstreamHttpClient.Response response = http.post(
                "/v1/sellers/auth-state",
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
