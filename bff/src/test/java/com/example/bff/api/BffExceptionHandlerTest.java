package com.example.bff.api;

import com.example.bff.application.BffConflictException;
import com.example.bff.application.BffInvalidIdempotencyKeyException;
import com.example.bff.application.BffNotFoundException;
import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.application.BffValidationException;
import com.example.bff.upstream.UpstreamFailureException;
import com.example.bff.upstream.UpstreamHttpException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BffExceptionHandlerTest {

    private final BffExceptionHandler handler = new BffExceptionHandler();

    @Test
    void mapsBffExceptionsToProblemDetailWithCode() {
        assertProblem(
                handler.unauthorized(new BffUnauthorizedException("Customer session is required")),
                401,
                "unauthorized",
                "Customer session is required"
        );
        assertProblem(
                handler.validation(new BffValidationException("Invalid request")),
                400,
                "validation_error",
                "Invalid request"
        );
        assertProblem(
                handler.invalidIdempotencyKey(new BffInvalidIdempotencyKeyException("Idempotency-Key header is required")),
                400,
                "invalid_idempotency_key",
                "Idempotency-Key header is required"
        );
        assertProblem(
                handler.notFound(new BffNotFoundException("order_not_found", "Order not found")),
                404,
                "order_not_found",
                "Order not found"
        );
        assertProblem(
                handler.conflict(new BffConflictException("product_not_available", "Product is not available")),
                409,
                "product_not_available",
                "Product is not available"
        );
    }

    @Test
    void preservesUpstreamClientErrorStatusAndCode() {
        assertProblem(
                handler.upstreamClientError(new UpstreamHttpException(
                        409,
                        "duplicate_email",
                        "Email already exists",
                        "customer-service"
                )),
                409,
                "duplicate_email",
                "Email already exists"
        );
        assertProblem(
                handler.upstreamClientError(new UpstreamHttpException(
                        404,
                        "product_not_found",
                        "Product not found",
                        "product-service"
                )),
                404,
                "product_not_found",
                "Product not found"
        );
    }

    @Test
    void mapsUpstreamFailuresToGatewayStatuses() {
        assertProblem(
                handler.upstreamFailure(UpstreamFailureException.unavailable("order-service")),
                503,
                "upstream_unavailable",
                "Upstream service is unavailable: order-service"
        );
        assertProblem(
                handler.upstreamFailure(UpstreamFailureException.timeout("payment-service")),
                504,
                "upstream_timeout",
                "Upstream service timed out: payment-service"
        );
        assertProblem(
                handler.upstreamFailure(UpstreamFailureException.upstreamError("product-service", 503)),
                502,
                "upstream_error",
                "Upstream service returned HTTP 503: product-service"
        );
        assertProblem(
                handler.upstreamFailure(UpstreamFailureException.invalidResponse("notification-service")),
                502,
                "upstream_error",
                "Upstream service returned an invalid response: notification-service"
        );
    }

    private static void assertProblem(
            ResponseEntity<ProblemDetail> response,
            int expectedStatus,
            String expectedCode,
            String expectedDetail
    ) {
        assertEquals(expectedStatus, response.getStatusCode().value());
        ProblemDetail body = response.getBody();
        assertEquals(expectedStatus, body.getStatus());
        assertEquals(expectedCode, body.getProperties().get("code"));
        assertEquals(expectedDetail, body.getDetail());
    }
}
