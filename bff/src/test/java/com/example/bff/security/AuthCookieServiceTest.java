package com.example.bff.security;

import com.example.bff.config.BffProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthCookieServiceTest {

    private static final Duration REFRESH_TTL = Duration.ofDays(7);

    private static BffProperties properties(Duration refreshTtl, boolean secure) {
        return new BffProperties(
                "test-session-secret-value",
                Duration.ofDays(1),
                secure,
                "admin-token",
                List.of("http://localhost:5173"),
                "2026-12",
                "test-bff-jwt-secret-at-least-32-bytes-long",
                Duration.ofMinutes(15),
                refreshTtl
        );
    }

    @Test
    void setsCustomerRefreshCookieWithExpectedAttributes() {
        AuthCookieService service = new AuthCookieService(properties(REFRESH_TTL, false));

        ResponseCookie cookie = service.customerRefreshCookie("refresh-token");

        assertEquals("bff_refresh_token", cookie.getName());
        assertEquals("refresh-token", cookie.getValue());
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.isSecure());
        assertEquals("Lax", cookie.getSameSite());
        assertEquals("/api/auth", cookie.getPath());
        assertEquals(REFRESH_TTL, cookie.getMaxAge());
    }

    @Test
    void setsSellerRefreshCookieSeparatelyFromCustomerCookie() {
        AuthCookieService service = new AuthCookieService(properties(REFRESH_TTL, false));

        ResponseCookie cookie = service.sellerRefreshCookie("seller-refresh-token");

        assertEquals("bff_seller_refresh_token", cookie.getName());
        assertEquals("seller-refresh-token", cookie.getValue());
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.isSecure());
        assertEquals("Lax", cookie.getSameSite());
        assertEquals("/api/seller/auth", cookie.getPath());
        assertEquals(REFRESH_TTL, cookie.getMaxAge());
    }

    @Test
    void clearsRefreshCookiesWithZeroMaxAgeAndMatchingPath() {
        AuthCookieService service = new AuthCookieService(properties(REFRESH_TTL, false));

        ResponseCookie customer = service.clearCustomerRefreshCookie();
        ResponseCookie seller = service.clearSellerRefreshCookie();

        assertEquals("bff_refresh_token", customer.getName());
        assertEquals("", customer.getValue());
        assertEquals(Duration.ZERO, customer.getMaxAge());
        assertEquals("/api/auth", customer.getPath());
        assertTrue(customer.isHttpOnly());
        assertEquals("Lax", customer.getSameSite());

        assertEquals("bff_seller_refresh_token", seller.getName());
        assertEquals("", seller.getValue());
        assertEquals(Duration.ZERO, seller.getMaxAge());
        assertEquals("/api/seller/auth", seller.getPath());
        assertTrue(seller.isHttpOnly());
        assertEquals("Lax", seller.getSameSite());
    }

    @Test
    void setsSecureFlagWhenConfigured() {
        AuthCookieService service = new AuthCookieService(properties(REFRESH_TTL, true));

        assertTrue(service.customerRefreshCookie("token").isSecure());
        assertTrue(service.clearCustomerRefreshCookie().isSecure());
        assertTrue(service.sellerRefreshCookie("token").isSecure());
        assertTrue(service.clearSellerRefreshCookie().isSecure());
    }

    @Test
    void rejectsMissingOrNonPositiveRefreshTtl() {
        assertThrows(IllegalArgumentException.class, () -> new AuthCookieService(
                properties(Duration.ZERO, false)
        ));
        assertThrows(IllegalArgumentException.class, () -> new AuthCookieService(
                properties(Duration.ofSeconds(-1), false)
        ));
        assertThrows(IllegalArgumentException.class, () -> new AuthCookieService(
                properties(null, false)
        ));
    }
}
