package com.example.product.seller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

@Component("httpSellerDirectoryClient")
public class HttpSellerDirectoryClient implements SellerDirectoryClient {

    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final JsonMapper jsonMapper;
    private final String baseUrl;
    private final String token;
    private final Duration requestTimeout;
    private final HttpClient httpClient;

    public HttpSellerDirectoryClient(
            JsonMapper jsonMapper,
            @Value("${app.seller-directory.base-url:http://localhost:8089}") String baseUrl,
            @Value("${app.seller-directory.token:local-dev-token}") String token,
            @Value("${app.seller-directory.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.seller-directory.request-timeout:4s}") Duration requestTimeout
    ) {
        if (jsonMapper == null) {
            throw new IllegalArgumentException("JsonMapper must not be null");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Seller service base URL must not be blank");
        }
        if (connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout == null || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid seller service HTTP timeouts");
        }
        this.jsonMapper = jsonMapper;
        this.baseUrl = stripTrailingSlash(baseUrl.trim());
        this.token = token == null ? "" : token;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
    }

    @Override
    public void requireSeller(UUID sellerId) {
        Objects.requireNonNull(sellerId, "sellerId must not be null");
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create(baseUrl + "/v1/sellers/" + sellerId)
                )
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .GET();
        if (!token.isBlank()) {
            builder.header("Authorization", "Bearer " + token);
        }

        HttpResponse<String> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException exception) {
            throw new SellerDirectoryUnavailableException(
                    "Seller service request timed out",
                    exception
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SellerDirectoryUnavailableException(
                    "Seller service request was interrupted",
                    exception
            );
        } catch (IOException exception) {
            throw new SellerDirectoryUnavailableException(
                    "Seller service I/O error: " + exception.getMessage(),
                    exception
            );
        }
        handleResponse(response.statusCode(), response.body(), sellerId);
    }

    private void handleResponse(int status, String body, UUID sellerId) {
        if (status == 200) {
            validateSeller(sellerId, body);
            return;
        }
        if (status == 404) {
            throw new SellerNotFoundException(sellerId);
        }
        if (status == 408 || status == 425 || status == 429 || status >= 500) {
            throw new SellerDirectoryUnavailableException(
                    "Seller service returned HTTP " + status
            );
        }
        throw new SellerDirectoryContractException(
                "Unexpected seller service HTTP status " + status
        );
    }

    private void validateSeller(UUID sellerId, String body) {
        if (body == null || body.isBlank()) {
            throw new SellerDirectoryContractException("Seller service response body is empty");
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new SellerDirectoryContractException(
                        "Seller service response must be a JSON object"
                );
            }
            JsonNode idNode = root.get("sellerId");
            if (idNode == null || !idNode.isString()
                    || !sellerId.toString().equals(idNode.asString())) {
                throw new SellerDirectoryContractException(
                        "Seller service response has no matching sellerId"
                );
            }
        } catch (JacksonException exception) {
            throw new SellerDirectoryContractException(
                    "Invalid seller service response JSON",
                    exception
            );
        }
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
