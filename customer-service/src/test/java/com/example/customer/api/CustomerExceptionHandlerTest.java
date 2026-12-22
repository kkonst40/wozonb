package com.example.customer.api;

import com.example.customer.application.CustomerNotFoundException;
import com.example.customer.application.DuplicateEmailException;
import com.example.customer.application.InvalidCredentialsException;
import com.example.customer.application.InvalidCurrentPasswordException;
import com.example.customer.application.InvalidCustomerException;
import com.example.customer.application.InvalidRefreshTokenException;
import com.example.customer.config.CustomerUnauthorizedException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Collections;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CustomerExceptionHandlerTest {

    private final CustomerExceptionHandler handler = new CustomerExceptionHandler();

    @Test
    void mapsNotFoundToCustomerNotFound() {
        ResponseEntity<ProblemDetail> response = handler.customerNotFound(
                new CustomerNotFoundException(UUID.randomUUID())
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("customer_not_found", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsDuplicateEmailToConflict() {
        ResponseEntity<ProblemDetail> response = handler.duplicateEmail(
                new DuplicateEmailException("demo@example.com")
        );

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("duplicate_email", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidCustomerToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.invalidCustomer(
                new InvalidCustomerException("invalid")
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidCredentialsToUnauthorized() {
        ResponseEntity<ProblemDetail> response = handler.invalidCredentials(
                new InvalidCredentialsException()
        );

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("invalid_credentials", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidRefreshTokenToUnauthorized() {
        ResponseEntity<ProblemDetail> response = handler.invalidRefreshToken(
                new InvalidRefreshTokenException()
        );

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("invalid_refresh_token", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsInvalidCurrentPasswordToBadRequest() {
        ResponseEntity<ProblemDetail> response = handler.invalidCurrentPassword(
                new InvalidCurrentPasswordException()
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("invalid_current_password", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsUnauthorizedToUnauthorized() {
        ResponseEntity<ProblemDetail> response = handler.unauthorized(
                new CustomerUnauthorizedException()
        );

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("unauthorized", response.getBody().getProperties().get("code"));
    }

    @Test
    void mapsMissingRequestParameterToValidationError() {
        ResponseEntity<ProblemDetail> response = handler.missingParameter(
                new MissingServletRequestParameterException("email", "String")
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertEquals(
                "Missing required request parameter: email",
                response.getBody().getDetail()
        );
    }

    @Test
    void mapsBeanValidationErrorsToValidationError() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
        bindingResult.addError(new FieldError("request", "email", "must not be blank"));
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(
                mock(MethodParameter.class),
                bindingResult
        );

        ResponseEntity<ProblemDetail> response = handler.validation(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertEquals("email: must not be blank", response.getBody().getDetail());
    }

    @Test
    void mapsConstraintViolationsToValidationError() {
        Path path = new Path() {
            @Override
            public Iterator<Node> iterator() {
                return Collections.emptyIterator();
            }

            @Override
            public String toString() {
                return "page";
            }
        };
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("must be greater than or equal to 0");
        ConstraintViolationException exception = new ConstraintViolationException(Set.of(violation));

        ResponseEntity<ProblemDetail> response = handler.constraintViolation(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertEquals(
                "page: must be greater than or equal to 0",
                response.getBody().getDetail()
        );
    }

    @Test
    void mapsHandlerMethodValidationToValidationError() {
        ResponseEntity<ProblemDetail> response = handler.handlerMethodValidation(
                mock(HandlerMethodValidationException.class)
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertEquals("Invalid request parameter", response.getBody().getDetail());
    }

    @Test
    void mapsUnreadableBodyToValidationError() {
        ResponseEntity<ProblemDetail> response = handler.unreadableBody(
                mock(HttpMessageNotReadableException.class)
        );

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertEquals("Malformed request body", response.getBody().getDetail());
    }

    @Test
    void mapsTypeMismatchToValidationError() {
        MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                "not-a-uuid",
                UUID.class,
                "customerId",
                null,
                new IllegalArgumentException("bad uuid")
        );

        ResponseEntity<ProblemDetail> response = handler.typeMismatch(exception);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("validation_error", response.getBody().getProperties().get("code"));
        assertEquals("Invalid value for customerId", response.getBody().getDetail());
    }
}
