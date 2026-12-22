package com.example.bff.security;

import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.config.BffProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionServiceTest {

    private static BffProperties properties(Duration ttl) {
        return properties("test-session-secret-value", ttl, false);
    }

    private static BffProperties properties(String secret, Duration ttl, boolean secure) {
        return new BffProperties(
                secret,
                ttl,
                secure,
                "admin-token",
                List.of("http://localhost:5173"),
                "2026-12",
                "test-bff-jwt-secret-at-least-32-bytes-long",
                Duration.ofMinutes(15),
                Duration.ofDays(7)
        );
    }

    @Test
    void signsAndVerifiesAdminSessionCookie() {
        SessionService service = new SessionService(properties(Duration.ofMinutes(5)));

        ResponseCookie cookie = service.adminCookie();

        assertEquals(SessionService.ADMIN_COOKIE, cookie.getName());
        assertEquals("bff_admin_session", cookie.getName());
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.isSecure());
        assertEquals("Lax", cookie.getSameSite());
        assertEquals("/", cookie.getPath());
        assertTrue(service.isAdmin(cookie.getValue()));
        service.requireAdmin(cookie.getValue());
        assertFalse(service.isAdmin(null));
        assertFalse(service.isAdmin("bad-cookie"));
        assertFalse(service.isAdmin(cookie.getValue() + "tampered"));
        assertThrows(BffUnauthorizedException.class, () -> service.requireAdmin(null));
        assertThrows(BffUnauthorizedException.class, () -> service.requireAdmin("bad-cookie"));
        assertThrows(BffUnauthorizedException.class, () -> service.requireAdmin(cookie.getValue() + "tampered"));
    }

    @Test
    void rejectsExpiredAdminCookie() throws InterruptedException {
        SessionService expired = new SessionService(properties(Duration.ofMillis(1)));
        ResponseCookie expiredAdmin = expired.adminCookie();
        Thread.sleep(20);
        assertFalse(expired.isAdmin(expiredAdmin.getValue()));
        assertThrows(BffUnauthorizedException.class, () -> expired.requireAdmin(expiredAdmin.getValue()));
    }

    @Test
    void rejectsCookieSignedWithDifferentSecret() {
        SessionService first = new SessionService(properties("first-session-secret", Duration.ofMinutes(5), false));
        SessionService second = new SessionService(properties("second-session-secret", Duration.ofMinutes(5), false));

        ResponseCookie cookie = first.adminCookie();

        assertTrue(first.isAdmin(cookie.getValue()));
        assertFalse(second.isAdmin(cookie.getValue()));
    }

    @Test
    void setsSecureCookieFlagWhenConfigured() {
        SessionService service = new SessionService(
                properties("test-session-secret-value", Duration.ofMinutes(5), true)
        );

        ResponseCookie admin = service.adminCookie();
        ResponseCookie clear = service.clearAdminCookie();

        assertTrue(admin.isSecure());
        assertTrue(admin.isHttpOnly());
        assertEquals("Lax", admin.getSameSite());
        assertTrue(clear.isSecure());
        assertTrue(clear.isHttpOnly());
        assertEquals("Lax", clear.getSameSite());
    }

    @Test
    void rejectsBlankSecretAndNonPositiveTtl() {
        assertThrows(IllegalArgumentException.class, () -> new SessionService(
                properties(null, Duration.ofMinutes(5), false)
        ));
        assertThrows(IllegalArgumentException.class, () -> new SessionService(
                properties("   ", Duration.ofMinutes(5), false)
        ));
        assertThrows(IllegalArgumentException.class, () -> new SessionService(
                properties("test-session-secret-value", Duration.ZERO, false)
        ));
        assertThrows(IllegalArgumentException.class, () -> new SessionService(
                properties("test-session-secret-value", Duration.ofSeconds(-1), false)
        ));
        assertThrows(IllegalArgumentException.class, () -> new SessionService(
                properties("test-session-secret-value", null, false)
        ));
    }

    @Test
    void clearsAdminCookieWithZeroMaxAge() {
        SessionService service = new SessionService(properties(Duration.ofMinutes(5)));

        ResponseCookie cleared = service.clearAdminCookie();

        assertEquals(SessionService.ADMIN_COOKIE, cleared.getName());
        assertEquals("", cleared.getValue());
        assertEquals(Duration.ZERO, cleared.getMaxAge());
        assertEquals("/", cleared.getPath());
        assertTrue(cleared.isHttpOnly());
        assertEquals("Lax", cleared.getSameSite());
    }
}
