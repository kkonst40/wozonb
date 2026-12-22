package com.example.cart.api;

import com.example.cart.application.CartCurrencyConflictException;
import com.example.cart.application.CartItemLimitExceededException;
import com.example.cart.application.CartQuantityExceededException;
import com.example.cart.application.InvalidCartException;
import com.example.cart.config.CartUnauthorizedException;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CartExceptionHandlerTest {

    private final CartExceptionHandler handler = new CartExceptionHandler();

    @Test
    void mapsAllDomainExceptions() {
        assertProblem(
                handler.unauthorized(new CartUnauthorizedException()),
                HttpStatus.UNAUTHORIZED,
                "unauthorized",
                "Invalid or missing bearer token"
        );
        assertProblem(
                handler.invalidCart(new InvalidCartException("bad")),
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "bad"
        );
        assertProblem(
                handler.currencyConflict(new CartCurrencyConflictException("conflict")),
                HttpStatus.CONFLICT,
                "cart_currency_conflict",
                "conflict"
        );
        assertProblem(
                handler.quantityExceeded(new CartQuantityExceededException("too many")),
                HttpStatus.CONFLICT,
                "cart_quantity_exceeded",
                "too many"
        );
        assertProblem(
                handler.itemLimitExceeded(new CartItemLimitExceededException("limit")),
                HttpStatus.CONFLICT,
                "cart_item_limit_exceeded",
                "limit"
        );
    }

    @Test
    void mapsValidationFailures() throws Exception {
        Method method = CartExceptionHandlerTest.class
                .getDeclaredMethod("sampleEndpoint", String.class);
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(
                new Object(), "request");
        binding.addError(new FieldError(
                "request", "quantity", "must be between 1 and 999"));
        MethodArgumentNotValidException argumentNotValid =
                new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);

        assertProblem(
                handler.validation(argumentNotValid),
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "quantity: must be between 1 and 999"
        );

        BeanPropertyBindingResult emptyBinding = new BeanPropertyBindingResult(
                new Object(), "request");
        assertProblem(
                handler.validation(new MethodArgumentNotValidException(
                        new MethodParameter(method, 0), emptyBinding)),
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Invalid request"
        );

        assertProblem(
                handler.constraintViolation(
                        new ConstraintViolationException("bad", Set.of())),
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Invalid request"
        );
        assertProblem(
                handler.unreadableBody(new HttpMessageNotReadableException(
                        "broken json", new MockHttpInputMessage(new byte[0]))),
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Malformed request body"
        );
        assertProblem(
                handler.typeMismatch(new MethodArgumentTypeMismatchException(
                        "not-a-uuid",
                        UUID.class,
                        "customerId",
                        new MethodParameter(method, 0),
                        new IllegalArgumentException("bad uuid")
                )),
                HttpStatus.BAD_REQUEST,
                "validation_error",
                "Invalid value for customerId"
        );
    }

    @SuppressWarnings("unused")
    private void sampleEndpoint(String value) {
    }

    private void assertProblem(
            ResponseEntity<ProblemDetail> response,
            HttpStatus status,
            String code,
            String detail
    ) {
        assertEquals(status, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(code, body.getProperties().get("code"));
        assertEquals(status.value(), body.getStatus());
        assertEquals(detail, body.getDetail());
    }
}
