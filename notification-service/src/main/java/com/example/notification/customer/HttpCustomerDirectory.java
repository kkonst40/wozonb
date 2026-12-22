package com.example.notification.customer;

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
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

@Component("httpCustomerDirectory")
public class HttpCustomerDirectory implements CustomerDirectory {

    private static final String CUSTOMERS_PATH = "/v1/customers/";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final URI customersUri;
    private final String token;
    private final Duration requestTimeout;

    public HttpCustomerDirectory(
            JsonMapper jsonMapper,
            @Value("${app.customer.base-url:http://localhost:8085}") String baseUrl,
            @Value("${app.customer.token:local-dev-token}") String token,
            @Value("${app.customer.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.customer.request-timeout:6s}") Duration requestTimeout
    ) {
        if (connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid customer service HTTP timeouts");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Customer service base URL must not be blank");
        }
        this.jsonMapper = jsonMapper;
        this.token = token;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        this.customersUri = URI.create(stripTrailingSlash(baseUrl) + CUSTOMERS_PATH);
    }

    @Override
    public CustomerContact lookup(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId must not be null");

        HttpRequest request = HttpRequest.newBuilder(customersUri.resolve(customerId.toString()))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header(AUTHORIZATION_HEADER, "Bearer " + token)
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .GET()
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TransientCustomerDirectoryException(
                    "Customer service request was interrupted",
                    exception
            );
        } catch (IOException exception) {
            throw new TransientCustomerDirectoryException(
                    "Customer service I/O error: " + exception.getMessage(),
                    exception
            );
        }

        return toContact(response.statusCode(), response.body(), customerId);
    }

    private CustomerContact toContact(int httpStatus, String body, UUID requestedCustomerId) {
        if (httpStatus == 200) {
            return parseContact(body, requestedCustomerId);
        }
        if (httpStatus == 408 || httpStatus == 425 || httpStatus == 429 || httpStatus >= 500) {
            throw new TransientCustomerDirectoryException(errorMessage(httpStatus, body));
        }
        if (httpStatus >= 400) {
            throw new PermanentCustomerDirectoryException(errorMessage(httpStatus, body));
        }
        throw new PermanentCustomerDirectoryException(
                "Unexpected customer service HTTP status " + httpStatus
        );
    }

    private CustomerContact parseContact(String body, UUID requestedCustomerId) {
        if (body == null || body.isBlank()) {
            throw new PermanentCustomerDirectoryException("Customer service response body is empty");
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new PermanentCustomerDirectoryException(
                        "Customer service response must be a JSON object"
                );
            }
            JsonNode customerIdNode = root.get("customerId");
            JsonNode emailNode = root.get("email");
            if (customerIdNode == null || !customerIdNode.isString()) {
                throw new PermanentCustomerDirectoryException(
                        "Customer service response has no textual customerId"
                );
            }
            if (emailNode == null || !emailNode.isString()) {
                throw new PermanentCustomerDirectoryException(
                        "Customer service response has no textual email"
                );
            }

            UUID customerId;
            try {
                customerId = UUID.fromString(customerIdNode.asString());
            } catch (IllegalArgumentException exception) {
                throw new PermanentCustomerDirectoryException(
                        "Customer service response contains an invalid customerId",
                        exception
                );
            }
            String email = emailNode.asString();
            if (!requestedCustomerId.equals(customerId)) {
                throw new PermanentCustomerDirectoryException(
                        "Customer service returned a different customerId"
                );
            }
            if (email.isBlank()) {
                throw new PermanentCustomerDirectoryException(
                        "Customer service response contains a blank email"
                );
            }
            return new CustomerContact(customerId, email);
        } catch (JacksonException exception) {
            throw new PermanentCustomerDirectoryException(
                    "Invalid customer service response JSON",
                    exception
            );
        }
    }

    private String errorMessage(int httpStatus, String body) {
        if (body == null || body.isBlank()) {
            return "Customer service error HTTP " + httpStatus;
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null) {
                return "Customer service error HTTP " + httpStatus;
            }
            JsonNode error = root.get("error");
            if (error != null && error.isObject()) {
                String code = error.path("code").asString("");
                String message = error.path("message").asString("");
                if (!code.isBlank() || !message.isBlank()) {
                    return "Customer service error HTTP " + httpStatus
                            + " [" + code + "]: " + message;
                }
            }
        } catch (JacksonException ignored) {
            // Fall back to a generic message below.
        }
        return "Customer service error HTTP " + httpStatus;
    }

    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;
    }
}
