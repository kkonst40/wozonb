package com.example.bff.api;

import com.example.bff.api.dto.ChangePasswordRequest;
import com.example.bff.api.dto.SellerAuthResponse;
import com.example.bff.api.dto.SellerLoginRequest;
import com.example.bff.api.dto.SellerProfileRequest;
import com.example.bff.application.AuthService;
import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.application.MediaFacade;
import com.example.bff.security.AuthCookieService;
import com.example.bff.upstream.SellerClient;
import com.example.bff.upstream.dto.SellerDto;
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
public class SellerAuthController {

    private final AuthService authService;
    private final AuthCookieService cookieService;
    private final SellerClient sellerClient;
    private final MediaFacade mediaFacade;

    public SellerAuthController(
            AuthService authService,
            AuthCookieService cookieService,
            SellerClient sellerClient,
            MediaFacade mediaFacade
    ) {
        this.authService = authService;
        this.cookieService = cookieService;
        this.sellerClient = sellerClient;
        this.mediaFacade = mediaFacade;
    }

    @PostMapping("/api/seller/auth/login")
    public ResponseEntity<SellerAuthResponse> login(@Valid @RequestBody SellerLoginRequest request) {
        AuthService.AuthSession<SellerDto> session = authService.loginSeller(
                request.email(),
                request.password()
        );
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookieService.sellerRefreshCookie(session.refreshToken()).toString()
                )
                .body(response(session));
    }

    @PostMapping("/api/seller/auth/refresh")
    public ResponseEntity<?> refresh(
            @CookieValue(value = AuthCookieService.SELLER_REFRESH_COOKIE, required = false)
            String refreshToken
    ) {
        try {
            AuthService.AuthSession<SellerDto> session = authService.refreshSeller(refreshToken);
            return ResponseEntity.ok()
                    .header(
                            HttpHeaders.SET_COOKIE,
                            cookieService.sellerRefreshCookie(session.refreshToken()).toString()
                    )
                    .body(response(session));
        } catch (BffUnauthorizedException exception) {
            return invalidRefresh(exception);
        }
    }

    @PostMapping("/api/seller/auth/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(value = AuthCookieService.SELLER_REFRESH_COOKIE, required = false)
            String refreshToken
    ) {
        authService.logoutSeller(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookieService.clearSellerRefreshCookie().toString())
                .build();
    }

    @GetMapping("/api/seller/me")
    public SellerDto me(@AuthenticationPrincipal Jwt jwt) {
        return mediaFacade.enrich(sellerClient.getById(subject(jwt)));
    }

    @PutMapping("/api/seller/me")
    public SellerDto updateMe(
            @Valid @RequestBody SellerProfileRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return mediaFacade.enrich(sellerClient.update(
                subject(jwt),
                new SellerProfilePayload(request.name(), request.email())
        ));
    }

    @PutMapping("/api/seller/me/password")
    public ResponseEntity<Void> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        authService.changeSellerPassword(
                subject(jwt),
                request.currentPassword(),
                request.newPassword()
        );
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookieService.clearSellerRefreshCookie().toString())
                .build();
    }

    private SellerAuthResponse response(AuthService.AuthSession<SellerDto> session) {
        return new SellerAuthResponse(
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
                .header(HttpHeaders.SET_COOKIE, cookieService.clearSellerRefreshCookie().toString())
                .body(problem);
    }

    private UUID subject(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private record SellerProfilePayload(String name, String email) {
    }
}
