package com.example.bff.security;

import com.example.bff.config.BffProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class AuthCookieService {

    public static final String REFRESH_COOKIE = "bff_refresh_token";
    public static final String SELLER_REFRESH_COOKIE = "bff_seller_refresh_token";
    public static final String REFRESH_PATH = "/api/auth";
    public static final String SELLER_REFRESH_PATH = "/api/seller/auth";

    private final Duration refreshTtl;
    private final boolean secure;

    public AuthCookieService(BffProperties properties) {
        if (properties.refreshTokenTtl() == null || properties.refreshTokenTtl().isNegative()
                || properties.refreshTokenTtl().isZero()) {
            throw new IllegalArgumentException("BFF refresh token TTL must be positive");
        }
        this.refreshTtl = properties.refreshTokenTtl();
        this.secure = properties.cookieSecure();
    }

    public ResponseCookie customerRefreshCookie(String token) {
        return cookie(REFRESH_COOKIE, REFRESH_PATH, token, refreshTtl);
    }

    public ResponseCookie clearCustomerRefreshCookie() {
        return cookie(REFRESH_COOKIE, REFRESH_PATH, "", Duration.ZERO);
    }

    public ResponseCookie sellerRefreshCookie(String token) {
        return cookie(SELLER_REFRESH_COOKIE, SELLER_REFRESH_PATH, token, refreshTtl);
    }

    public ResponseCookie clearSellerRefreshCookie() {
        return cookie(SELLER_REFRESH_COOKIE, SELLER_REFRESH_PATH, "", Duration.ZERO);
    }

    private ResponseCookie cookie(String name, String path, String value, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path(path)
                .maxAge(maxAge)
                .build();
    }
}
