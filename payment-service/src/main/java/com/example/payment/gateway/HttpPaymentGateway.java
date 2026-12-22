package com.example.payment.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

@Component("httpPaymentGateway")
public class HttpPaymentGateway implements PaymentGateway {

    private static final String CHARGES_PATH = "/v1/charges";
    private static final String PAYMENT_METHODS_PATH = "/v1/payment_methods";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final URI chargesUri;
    private final URI paymentMethodsUri;
    private final String token;
    private final Duration requestTimeout;

    public HttpPaymentGateway(
            JsonMapper jsonMapper,
            @Value("${app.gateway.base-url:http://localhost:8082}") String baseUrl,
            @Value("${app.gateway.token:local-dev-token}") String token,
            @Value("${app.gateway.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.gateway.request-timeout:6s}") Duration requestTimeout
    ) {
        if (connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid payment gateway HTTP timeouts");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Payment gateway base URL must not be blank");
        }
        this.jsonMapper = jsonMapper;
        this.token = token;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        String normalizedBaseUrl = stripTrailingSlash(baseUrl);
        this.chargesUri = URI.create(normalizedBaseUrl + CHARGES_PATH);
        this.paymentMethodsUri = URI.create(normalizedBaseUrl + PAYMENT_METHODS_PATH);
    }

    @Override
    public PaymentMethodDetails fetchPaymentMethod(String providerPaymentMethodId) {
        HttpRequest request = HttpRequest.newBuilder(paymentMethodUri(providerPaymentMethodId))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header(AUTHORIZATION_HEADER, "Bearer " + token)
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .GET()
                .build();

        HttpResponse<String> response = send(request);
        if (response.statusCode() == 200) {
            return parsePaymentMethod(response.body(), providerPaymentMethodId);
        }
        if (response.statusCode() == 404) {
            throw new PermanentPaymentGatewayException(
                    "Payment method not found in gateway: " + providerPaymentMethodId
            );
        }
        throw gatewayError(response.statusCode(), response.body());
    }

    @Override
    public PaymentMethodDetails confirmPaymentMethod(String providerPaymentMethodId, String challengeId) {
        if (challengeId == null || challengeId.isBlank()) {
            throw new PermanentPaymentGatewayException("3DS challenge id must not be blank");
        }
        URI uri = URI.create(paymentMethodUri(providerPaymentMethodId) + "/confirm");
        String body;
        try {
            body = jsonMapper.writeValueAsString(new ConfirmRequest(challengeId));
        } catch (JacksonException exception) {
            throw new PermanentPaymentGatewayException("Could not serialize 3DS confirmation", exception);
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header(AUTHORIZATION_HEADER, "Bearer " + token)
                .header(IDEMPOTENCY_HEADER, "confirm:" + providerPaymentMethodId)
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = send(request);
        if (response.statusCode() == 200) {
            return parsePaymentMethod(response.body(), providerPaymentMethodId);
        }
        throw gatewayError(response.statusCode(), response.body());
    }

    @Override
    public PaymentLookupResult lookupCharge(PaymentCharge expectedCharge, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new PermanentPaymentGatewayException("Idempotency key must not be blank");
        }
        URI uri = URI.create(chargesUri + "/lookup?idempotencyKey="
                + UriUtils.encodeQueryParam(idempotencyKey, StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header(AUTHORIZATION_HEADER, "Bearer " + token)
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .GET()
                .build();

        HttpResponse<String> response = send(request);
        if (response.statusCode() == 404) {
            return PaymentLookupResult.notFound();
        }
        if (response.statusCode() == 200) {
            validateLookupRequest(response.body(), expectedCharge);
            return PaymentLookupResult.found(parseSuccess(response.body()));
        }
        throw gatewayError(response.statusCode(), response.body());
    }

    private void validateLookupRequest(String body, PaymentCharge expectedCharge) {
        JsonNode root;
        try {
            root = responseObject(body);
            JsonNode storedRequest = root.get("request");
            if (storedRequest == null || !storedRequest.isObject()) {
                throw new UnknownPaymentOutcomeException(
                        "Payment gateway lookup response has no original charge request"
                );
            }
            JsonNode amount = storedRequest.get("amount");
            JsonNode capture = storedRequest.get("capture");
            JsonNode storedCredential = storedRequest.get("storedCredential");
            if (amount == null || !amount.isNumber()
                    || capture == null || !capture.isBoolean()
                    || storedCredential == null || !storedCredential.isObject()
                    || !expectedCharge.paymentId().toString().equals(text(storedRequest, "paymentId"))
                    || !expectedCharge.orderId().toString().equals(text(storedRequest, "orderId"))
                    || (expectedCharge.customerId() != null
                        && !expectedCharge.customerId().toString().equals(text(storedRequest, "customerId")))
                    || !Objects.equals(expectedCharge.paymentMethodId(), text(storedRequest, "paymentMethodId"))
                    || !Objects.equals(expectedCharge.mandateId(), text(storedRequest, "mandateId"))
                    || expectedCharge.amount().compareTo(amount.decimalValue()) != 0
                    || !Objects.equals(expectedCharge.currency(), text(storedRequest, "currency"))
                    || expectedCharge.capture() != capture.asBoolean()
                    || !Objects.equals(expectedCharge.initiator(), text(storedRequest, "initiator"))
                    || !Objects.equals(expectedCharge.storedCredentialReason(), text(storedCredential, "reason"))
                    || !Objects.equals(expectedCharge.storedCredentialUsage(), text(storedCredential, "usage"))
                    || !Objects.equals(expectedCharge.initialNetworkTransactionId(),
                            text(storedCredential, "previousTransactionId"))) {
                throw new UnknownPaymentOutcomeException(
                        "Payment gateway lookup found a charge with a different request"
                );
            }
        } catch (PermanentPaymentGatewayException exception) {
            throw new UnknownPaymentOutcomeException(
                    "Payment gateway lookup response is invalid",
                    exception
            );
        }
    }

    @Override
    public PaymentGatewayResult charge(PaymentCharge charge, String idempotencyKey) {
        HttpRequest request = HttpRequest.newBuilder(chargesUri)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header(AUTHORIZATION_HEADER, "Bearer " + token)
                .header(IDEMPOTENCY_HEADER, idempotencyKey)
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(serialize(charge)))
                .build();

        HttpResponse<String> response = send(request);
        return toResult(response.statusCode(), response.body());
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TransientPaymentGatewayException("Payment gateway request was interrupted", exception);
        } catch (IOException exception) {
            throw new TransientPaymentGatewayException("Payment gateway I/O error: " + exception.getMessage(), exception);
        }
    }

    private PaymentGatewayResult toResult(int httpStatus, String body) {
        if (httpStatus == 200 || httpStatus == 201) {
            return parseSuccess(body);
        }
        if (httpStatus == 409) {
            throw new UnknownPaymentOutcomeException(
                    "Payment gateway reported an idempotency conflict; charge must be reconciled"
            );
        }
        if (isTransientChargeStatus(httpStatus)) {
            throw new TransientPaymentGatewayException(errorMessage(httpStatus, body));
        }
        if (httpStatus >= 400) {
            throw new PermanentPaymentGatewayException(errorMessage(httpStatus, body));
        }
        throw new PermanentPaymentGatewayException(
                "Unexpected payment gateway HTTP status " + httpStatus
        );
    }

    private boolean isTransientChargeStatus(int httpStatus) {
        return (httpStatus >= 300 && httpStatus < 400)
                || httpStatus == 401
                || httpStatus == 403
                || httpStatus == 404
                || httpStatus == 405
                || httpStatus == 406
                || httpStatus == 408
                || httpStatus == 415
                || httpStatus == 425
                || httpStatus == 429
                || httpStatus >= 500;
    }

    private PaymentGatewayResult parseSuccess(String body) {
        try {
            return parseSuccessResponse(body);
        } catch (PermanentPaymentGatewayException exception) {
            throw new UnknownPaymentOutcomeException(
                    "Payment gateway returned an unparseable charge result",
                    exception
            );
        }
    }

    private PaymentGatewayResult parseSuccessResponse(String body) {
        JsonNode root = responseObject(body);
        String status = textualStatus(root);
        String gatewayReference = text(root, "gatewayReference");
        String gatewayPaymentId = text(root, "gatewayPaymentId");
        String authorizationCode = text(root, "authorizationCode");
        String declineCode = text(root, "declineCode");
        String networkTransactionId = text(root, "networkTransactionId");
        CardDetails card = parseCard(root.get("card"));
        String threeDsStatus = text(root, "threeDSecureStatus");
        JsonNode threeDs = root.get("threeDSecure");
        if (threeDs != null && threeDs.isObject()) {
            threeDsStatus = text(threeDs, "status");
        }

        return switch (status) {
            case "APPROVED" -> {
                if (gatewayReference == null || gatewayReference.isBlank()) {
                    throw new PermanentPaymentGatewayException(
                            "Payment gateway APPROVED response has no gatewayReference"
                    );
                }
                yield new PaymentGatewayResult(
                        PaymentGatewayResult.Status.APPROVED,
                        gatewayReference,
                        gatewayPaymentId,
                        authorizationCode,
                        declineCode,
                        networkTransactionId,
                        card,
                        threeDsStatus
                );
            }
            case "DECLINED" -> new PaymentGatewayResult(
                    PaymentGatewayResult.Status.DECLINED,
                    gatewayReference,
                    gatewayPaymentId,
                    authorizationCode,
                    declineCode != null ? declineCode : errorCode(root),
                    networkTransactionId,
                    card,
                    threeDsStatus
            );
            default -> throw new PermanentPaymentGatewayException(
                    "Unsupported payment gateway status " + status
            );
        };
    }

    private PaymentMethodDetails parsePaymentMethod(String body, String fallbackPaymentMethodId) {
        JsonNode root = responseObject(body);
        String status = textualStatus(root);
        GatewayPaymentMethodStatus methodStatus = switch (status) {
            case "ACTIVE" -> GatewayPaymentMethodStatus.ACTIVE;
            case "REQUIRES_ACTION", "PENDING_3DS" -> GatewayPaymentMethodStatus.REQUIRES_ACTION;
            default -> throw new PermanentPaymentGatewayException(
                    "Unsupported payment method status " + status
            );
        };
        String challengeId = null;
        JsonNode challenge = root.get("challenge");
        if (challenge != null && challenge.isObject()) {
            challengeId = text(challenge, "challengeId");
        }
        String paymentMethodId = text(root, "paymentMethodId");
        if (paymentMethodId == null || paymentMethodId.isBlank()) {
            paymentMethodId = fallbackPaymentMethodId;
        }
        return new PaymentMethodDetails(
                paymentMethodId,
                text(root, "customerId"),
                text(root, "mandateId"),
                text(root, "networkTransactionId"),
                methodStatus,
                challengeId,
                parseCard(root.get("card")),
                text(root, "mandateType"),
                text(root, "termsVersion")
        );
    }

    private JsonNode responseObject(String body) {
        if (body == null || body.isBlank()) {
            throw new PermanentPaymentGatewayException("Payment gateway response body is empty");
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new PermanentPaymentGatewayException("Payment gateway response must be a JSON object");
            }
            return root;
        } catch (JacksonException exception) {
            throw new PermanentPaymentGatewayException("Invalid payment gateway response JSON", exception);
        }
    }

    private String textualStatus(JsonNode root) {
        JsonNode statusNode = root.get("status");
        if (statusNode == null || !statusNode.isString()) {
            throw new PermanentPaymentGatewayException("Payment gateway response has no textual status");
        }
        return statusNode.asString();
    }

    private CardDetails parseCard(JsonNode cardNode) {
        if (cardNode == null || cardNode.isNull()) {
            return null;
        }
        if (!cardNode.isObject()) {
            throw new PermanentPaymentGatewayException("Payment gateway card details must be an object or null");
        }
        Integer expMonth = integer(cardNode, "expMonth");
        Integer expYear = integer(cardNode, "expYear");
        return new CardDetails(
                text(cardNode, "brand"),
                text(cardNode, "last4"),
                expMonth == null ? 0 : expMonth,
                expYear == null ? 0 : expYear,
                text(cardNode, "billingCountry"),
                text(cardNode, "fingerprint")
        );
    }

    private Integer integer(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isNumber()) {
            throw new PermanentPaymentGatewayException("Payment gateway field " + field + " must be a number");
        }
        return value.asInt();
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw new PermanentPaymentGatewayException("Payment gateway field " + field + " must be a string or null");
        }
        return value.asString();
    }

    private String errorCode(JsonNode root) {
        JsonNode error = root.get("error");
        if (error != null && error.isObject()) {
            return text(error, "code");
        }
        return null;
    }

    private RuntimeException gatewayError(int httpStatus, String body) {
        if (isTransientGatewayErrorStatus(httpStatus)) {
            return new TransientPaymentGatewayException(errorMessage(httpStatus, body));
        }
        return new PermanentPaymentGatewayException(errorMessage(httpStatus, body));
    }

    private boolean isTransientGatewayErrorStatus(int httpStatus) {
        return (httpStatus >= 300 && httpStatus < 400)
                || httpStatus == 401
                || httpStatus == 403
                || httpStatus == 405
                || httpStatus == 406
                || httpStatus == 408
                || httpStatus == 415
                || httpStatus == 425
                || httpStatus == 429
                || httpStatus >= 500;
    }

    private String serialize(PaymentCharge charge) {
        try {
            return jsonMapper.writeValueAsString(new ChargeRequest(
                    charge.paymentId().toString(),
                    charge.orderId().toString(),
                    charge.customerId() == null ? null : charge.customerId().toString(),
                    charge.amount(),
                    charge.currency(),
                    charge.paymentMethodId(),
                    charge.mandateId(),
                    charge.capture(),
                    charge.initiator(),
                    new StoredCredentialRequest(
                            charge.storedCredentialReason(),
                            charge.storedCredentialUsage(),
                            charge.initialNetworkTransactionId()
                    )
            ));
        } catch (JacksonException exception) {
            throw new PermanentPaymentGatewayException("Could not serialize payment gateway request", exception);
        }
    }

    private URI paymentMethodUri(String providerPaymentMethodId) {
        if (providerPaymentMethodId == null || providerPaymentMethodId.isBlank()) {
            throw new PermanentPaymentGatewayException("Payment method id must not be blank");
        }
        return URI.create(paymentMethodsUri + "/"
                + UriUtils.encodePathSegment(providerPaymentMethodId, StandardCharsets.UTF_8));
    }

    private String errorMessage(int httpStatus, String body) {
        if (body == null || body.isBlank()) {
            return "Payment gateway error HTTP " + httpStatus;
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            JsonNode error = root.get("error");
            if (error != null && error.isObject()) {
                String code = error.path("code").asString("");
                String message = error.path("message").asString("");
                if (!code.isBlank() || !message.isBlank()) {
                    return "Payment gateway error HTTP " + httpStatus
                            + " [" + code + "]: " + message;
                }
            }
        } catch (JacksonException ignored) {
            // Fall back to a generic message below.
        }
        return "Payment gateway error HTTP " + httpStatus;
    }

    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;
    }

    private record ChargeRequest(
            String paymentId,
            String orderId,
            String customerId,
            BigDecimal amount,
            String currency,
            String paymentMethodId,
            String mandateId,
            boolean capture,
            String initiator,
            StoredCredentialRequest storedCredential
    ) {
    }

    private record StoredCredentialRequest(
            String reason,
            String usage,
            String previousTransactionId
    ) {
    }

    private record ConfirmRequest(String challengeId) {
    }
}
