package com.example.bff.security;

import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.config.BffProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Service
public class SessionService {

    public static final String ADMIN_COOKIE = "bff_admin_session";

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] secret;
    private final Duration ttl;
    private final boolean secure;

    public SessionService(BffProperties properties) {
        if (properties.sessionSecret() == null || properties.sessionSecret().isBlank()) {
            throw new IllegalArgumentException("BFF session secret must not be blank");
        }
        if (properties.sessionTtl() == null || properties.sessionTtl().isNegative()
                || properties.sessionTtl().isZero()) {
            throw new IllegalArgumentException("BFF session TTL must be positive");
        }
        this.secret = properties.sessionSecret().getBytes(StandardCharsets.UTF_8);
        this.ttl = properties.sessionTtl();
        this.secure = properties.cookieSecure();
    }

    public ResponseCookie adminCookie() {
        long expiresAt = Instant.now().plus(ttl).getEpochSecond();
        String payload = "admin:" + expiresAt;
        return baseCookie(ADMIN_COOKIE, sign(payload), ttl);
    }

    public ResponseCookie clearAdminCookie() {
        return baseCookie(ADMIN_COOKIE, "", Duration.ZERO);
    }

    public void requireAdmin(String cookieValue) {
        if (!isAdmin(cookieValue)) {
            throw new BffUnauthorizedException("Admin session is required");
        }
    }

    public boolean isAdmin(String cookieValue) {
        String payload = verifiedPayload(cookieValue);
        if (payload == null) {
            return false;
        }
        String[] parts = payload.split(":", -1);
        if (parts.length != 2 || !"admin".equals(parts[0])) {
            return false;
        }
        try {
            return Instant.now().getEpochSecond() < Long.parseLong(parts[1]);
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    private ResponseCookie baseCookie(String name, String value, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
    }

    private String sign(String payload) {
        String encodedPayload = ENCODER.encodeToString(
                payload.getBytes(StandardCharsets.UTF_8)
        );
        byte[] signature = hmac(encodedPayload);
        return encodedPayload + "." + ENCODER.encodeToString(signature);
    }

    private String verifiedPayload(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        int separator = token.indexOf('.');
        if (separator <= 0 || separator != token.lastIndexOf('.') || separator == token.length() - 1) {
            return null;
        }
        String encodedPayload = token.substring(0, separator);
        String encodedSignature = token.substring(separator + 1);
        byte[] actualSignature;
        try {
            actualSignature = DECODER.decode(encodedSignature);
        } catch (IllegalArgumentException exception) {
            return null;
        }
        if (!MessageDigest.isEqual(hmac(encodedPayload), actualSignature)) {
            return null;
        }
        try {
            return new String(DECODER.decode(encodedPayload), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private byte[] hmac(String payload) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is not available", exception);
        }
    }
}
