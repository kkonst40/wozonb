package com.example.bff.api;

import com.example.bff.api.dto.ChangePasswordRequest;
import com.example.bff.api.dto.CustomerAuthResponse;
import com.example.bff.api.dto.LoginRequest;
import com.example.bff.api.dto.RegisterRequest;
import com.example.bff.api.dto.UpdateProfileRequest;
import com.example.bff.application.AuthService;
import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.application.MediaFacade;
import com.example.bff.security.AuthCookieService;
import com.example.bff.upstream.CustomerClient;
import com.example.bff.upstream.dto.CustomerDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Validated
public class AuthController {

    private final AuthService authService;
    private final AuthCookieService cookieService;
    private final CustomerClient customerClient;
    private final MediaFacade mediaFacade;

    public AuthController(
            AuthService authService,
            AuthCookieService cookieService,
            CustomerClient customerClient,
            MediaFacade mediaFacade
    ) {
        this.authService = authService;
        this.cookieService = cookieService;
        this.customerClient = customerClient;
        this.mediaFacade = mediaFacade;
    }

    @PostMapping("/api/auth/register")
    public ResponseEntity<CustomerAuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthService.AuthSession<CustomerDto> session = authService.register(
                request.email(),
                request.name(),
                request.password()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookieService.customerRefreshCookie(session.refreshToken()).toString()
                )
                .body(response(session));
    }

    @PostMapping("/api/auth/login")
    public ResponseEntity<CustomerAuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthService.AuthSession<CustomerDto> session = authService.login(
                request.email(),
                request.password()
        );
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookieService.customerRefreshCookie(session.refreshToken()).toString()
                )
                .body(response(session));
    }

    @PostMapping("/api/auth/refresh")
    public ResponseEntity<?> refresh(
            @CookieValue(value = AuthCookieService.REFRESH_COOKIE, required = false)
            String refreshToken
    ) {
        try {
            AuthService.AuthSession<CustomerDto> session = authService.refreshCustomer(refreshToken);
            return ResponseEntity.ok()
                    .header(
                            HttpHeaders.SET_COOKIE,
                            cookieService.customerRefreshCookie(session.refreshToken()).toString()
                    )
                    .body(response(session));
        } catch (BffUnauthorizedException exception) {
            return invalidRefresh(exception);
        }
    }

    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(value = AuthCookieService.REFRESH_COOKIE, required = false)
            String refreshToken
    ) {
        authService.logoutCustomer(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookieService.clearCustomerRefreshCookie().toString())
                .build();
    }

    @GetMapping("/api/me")
    public CustomerDto me(@AuthenticationPrincipal Jwt jwt) {
        return mediaFacade.enrich(customerClient.getById(subject(jwt)));
    }

    @PutMapping("/api/me")
    public CustomerDto updateMe(
            @Valid @RequestBody UpdateProfileRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return mediaFacade.enrich(customerClient.update(
                subject(jwt),
                new UpdateProfilePayload(request.email(), request.name())
        ));
    }

    @PutMapping("/api/me/password")
    public ResponseEntity<Void> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        authService.changeCustomerPassword(
                subject(jwt),
                request.currentPassword(),
                request.newPassword()
        );
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookieService.clearCustomerRefreshCookie().toString())
                .build();
    }

    private CustomerAuthResponse response(AuthService.AuthSession<CustomerDto> session) {
        return new CustomerAuthResponse(
                session.accessToken(),
                "Bearer",
                session.expiresIn(),
                mediaFacade.enrich(session.profile())
        );
    }

    private ResponseEntity<ProblemDetail> invalidRefresh(BffUnauthorizedException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, exception.getMessage());
        problem.setProperty("code", "unauthorized");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.SET_COOKIE, cookieService.clearCustomerRefreshCookie().toString())
                .body(problem);
    }

    private UUID subject(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private record UpdateProfilePayload(String email, String name) {
    }
}
