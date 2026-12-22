package com.example.seller.api;

import com.example.seller.api.dto.CreateSellerRequest;
import com.example.seller.application.DuplicateEmailException;
import com.example.seller.application.InvalidCredentialsException;
import com.example.seller.application.InvalidCurrentPasswordException;
import com.example.seller.application.InvalidRefreshTokenException;
import com.example.seller.application.InvalidSellerException;
import com.example.seller.application.SellerNotFoundException;
import com.example.seller.config.SellerUnauthorizedException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class SellerExceptionHandlerTest {

    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    private final SellerExceptionHandler handler = new SellerExceptionHandler();

    @Test
    void mapsNotFoundToSellerNotFound() {
        UUID sellerId = UUID.randomUUID();
        ResponseEntity<ProblemDetail> response = handler.sellerNotFound(
                new SellerNotFoundException(sellerId)
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(404, body.getStatus());
        assertEquals("Not Found", body.getTitle());
        assertEquals("Seller not found: " + sellerId, body.getDetail());
        assertEquals("seller_not_found", body.getProperties().get("code"));
    }

    @Test
    void mapsDuplicateEmailToConflict() {
        ResponseEntity<ProblemDetail> response = handler.duplicateEmail(
                new DuplicateEmailException("demo@example.com")
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(409, body.getStatus());
        assertEquals("Conflict", body.getTitle());
        assertEquals("Seller email already exists: demo@example.com", body.getDetail());
        assertEquals("duplicate_email", body.getProperties().get("code"));
    }

    @Test
    void mapsInvalidSellerToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.invalidSeller(
                new InvalidSellerException("invalid")
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(400, body.getStatus());
        assertEquals("Bad Request", body.getTitle());
        assertEquals("invalid", body.getDetail());
        assertEquals("validation_error", body.getProperties().get("code"));
    }

    @Test
    void mapsInvalidCredentialsToUnauthorized() {
        ResponseEntity<ProblemDetail> response = handler.invalidCredentials(
                new InvalidCredentialsException()
        );

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(401, body.getStatus());
        assertEquals("Unauthorized", body.getTitle());
        assertEquals("Invalid credentials", body.getDetail());
        assertEquals("invalid_credentials", body.getProperties().get("code"));
    }

    @Test
    void mapsInvalidRefreshTokenToUnauthorized() {
        ResponseEntity<ProblemDetail> response = handler.invalidRefreshToken(
                new InvalidRefreshTokenException()
        );

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(401, body.getStatus());
        assertEquals("Unauthorized", body.getTitle());
        assertEquals("Invalid refresh token", body.getDetail());
        assertEquals("invalid_refresh_token", body.getProperties().get("code"));
    }

    @Test
    void mapsInvalidCurrentPasswordToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.invalidCurrentPassword(
                new InvalidCurrentPasswordException()
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(400, body.getStatus());
        assertEquals("Bad Request", body.getTitle());
        assertEquals("Current password is incorrect", body.getDetail());
        assertEquals("invalid_current_password", body.getProperties().get("code"));
    }

    @Test
    void mapsUnauthorizedToUnauthorized() {
        ResponseEntity<ProblemDetail> response = handler.unauthorized(
                new SellerUnauthorizedException()
        );

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(401, body.getStatus());
        assertEquals("Unauthorized", body.getTitle());
        assertEquals("Missing or invalid Bearer token", body.getDetail());
        assertEquals("unauthorized", body.getProperties().get("code"));
    }

    @Test
    void mapsRequestBodyFieldValidationErrors() throws Exception {
        BeanPropertyBindingResult bindingResult =
                new BeanPropertyBindingResult(new Object(), "createSellerRequest");
        bindingResult.addError(new FieldError(
                "createSellerRequest",
                "name",
                "must not be blank"
        ));
        MethodParameter parameter = new MethodParameter(
                SellerExceptionHandlerTest.class.getDeclaredMethod(
                        "sampleRequest",
                        CreateSellerRequest.class
                ),
                0
        );
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(parameter, bindingResult);

        ResponseEntity<ProblemDetail> response = handler.validation(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(400, body.getStatus());
        assertEquals("Bad Request", body.getTitle());
        assertEquals("name: must not be blank", body.getDetail());
        assertEquals("validation_error", body.getProperties().get("code"));
    }

    @Test
    void mapsConstraintViolationToValidationError() {
        Set<ConstraintViolation<PagedRequest>> violations =
                VALIDATOR.validate(new PagedRequest(0));
        ConstraintViolationException exception = new ConstraintViolationException(violations);

        ResponseEntity<ProblemDetail> response = handler.constraintViolation(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(400, body.getStatus());
        assertEquals("Bad Request", body.getTitle());
        assertTrue(body.getDetail().startsWith("size: "));
        assertEquals("validation_error", body.getProperties().get("code"));
    }

    @Test
    void mapsHandlerMethodValidationToGenericValidationError() {
        HandlerMethodValidationException exception =
                new HandlerMethodValidationException(mock(MethodValidationResult.class));

        ResponseEntity<ProblemDetail> response = handler.handlerMethodValidation(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(400, body.getStatus());
        assertEquals("Bad Request", body.getTitle());
        assertEquals("Invalid request parameter", body.getDetail());
        assertEquals("validation_error", body.getProperties().get("code"));
    }

    @Test
    void mapsMalformedBodyToValidationError() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException(
                "malformed json",
                mock(HttpInputMessage.class)
        );

        ResponseEntity<ProblemDetail> response = handler.unreadableBody(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(400, body.getStatus());
        assertEquals("Bad Request", body.getTitle());
        assertEquals("Malformed request body", body.getDetail());
        assertEquals("validation_error", body.getProperties().get("code"));
    }

    @Test
    void mapsArgumentTypeMismatchToValidationError() {
        MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                "not-a-uuid",
                UUID.class,
                "sellerId",
                null,
                new IllegalArgumentException("bad uuid")
        );

        ResponseEntity<ProblemDetail> response = handler.typeMismatch(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertEquals(400, body.getStatus());
        assertEquals("Bad Request", body.getTitle());
        assertEquals("Invalid value for sellerId", body.getDetail());
        assertEquals("validation_error", body.getProperties().get("code"));
    }

    @SuppressWarnings("unused")
    private void sampleRequest(CreateSellerRequest request) {
    }

    private static final class PagedRequest {
        @Min(1)
        private final int size;

        private PagedRequest(int size) {
            this.size = size;
        }
    }
}
