package com.example.bff.security;

import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.config.BffProperties;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtTokenServiceTest {

    private static final String SECRET = "test-bff-jwt-secret-at-least-32-bytes-long";
    private static final Instant NOW = Instant.parse("2099-01-01T00:00:00Z");

    private static BffProperties properties(
            String jwtSecret,
            Duration accessTtl,
            Duration refreshTtl
    ) {
        return new BffProperties(
                "test-session-secret-value",
                Duration.ofDays(1),
                false,
                "admin-token",
                List.of("http://localhost:5173"),
                "2026-12",
                jwtSecret,
                accessTtl,
                refreshTtl
        );
    }

    @Test
    void issuesAccessAndRefreshTokensWithExpectedClaims() {
        JwtTokenService service = new JwtTokenService(
                properties(SECRET, Duration.ofMinutes(15), Duration.ofDays(7))
        );
        UUID subjectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID refreshTokenId = UUID.randomUUID();

        JwtTokenService.TokenPair pair = service.issue(
                subjectId,
                "customer",
                sessionId,
                refreshTokenId,
                7L,
                NOW
        );

        assertEquals(900L, pair.expiresIn());
        assertNotNull(pair.accessToken());
        assertNotNull(pair.refreshToken());
        assertNotEquals(pair.accessToken(), pair.refreshToken());

        Jwt access = service.accessTokenDecoder().decode(pair.accessToken());
        assertEquals(JwtTokenService.ISSUER, access.getClaimAsString("iss"));
        assertEquals(subjectId.toString(), access.getSubject());
        assertEquals("customer", access.getClaimAsString("role"));
        assertEquals("access", access.getClaimAsString("typ"));
        assertEquals(sessionId.toString(), access.getClaimAsString("sid"));
        assertEquals(7L, ((Number) access.getClaim("ver")).longValue());
        assertEquals(NOW.plus(Duration.ofMinutes(15)), access.getExpiresAt());
        assertEquals(NOW, access.getIssuedAt());
        assertNotNull(UUID.fromString(access.getId()));

        JwtTokenService.RefreshClaims refresh = service.parseRefreshToken(pair.refreshToken());
        assertEquals(subjectId, refresh.subjectId());
        assertEquals("customer", refresh.role());
        assertEquals(sessionId, refresh.sessionId());
        assertEquals(refreshTokenId, refresh.tokenId());
        assertEquals(7L, refresh.authVersion());
        assertEquals(NOW.plus(Duration.ofDays(7)), service.refreshExpiresAt(NOW));
    }

    @Test
    void rejectsTokenTypeConfusion() {
        JwtTokenService service = new JwtTokenService(
                properties(SECRET, Duration.ofMinutes(15), Duration.ofDays(7))
        );
        JwtTokenService.TokenPair pair = service.issue(
                UUID.randomUUID(),
                "seller",
                UUID.randomUUID(),
                UUID.randomUUID(),
                1L,
                NOW
        );

        assertThrows(JwtException.class, () -> service.accessTokenDecoder().decode(pair.refreshToken()));
        assertThrows(BffUnauthorizedException.class, () -> service.parseRefreshToken(pair.accessToken()));
        assertThrows(BffUnauthorizedException.class, () -> service.parseRefreshToken(null));
        assertThrows(BffUnauthorizedException.class, () -> service.parseRefreshToken("not-a-jwt"));
    }

    @Test
    void rejectsExpiredTokens() {
        JwtTokenService service = new JwtTokenService(
                properties(SECRET, Duration.ofMinutes(15), Duration.ofDays(7))
        );
        Instant past = Instant.now().minus(Duration.ofDays(8));
        JwtTokenService.TokenPair expired = service.issue(
                UUID.randomUUID(),
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                past
        );

        assertThrows(JwtException.class, () -> service.accessTokenDecoder().decode(expired.accessToken()));
        assertThrows(BffUnauthorizedException.class, () -> service.parseRefreshToken(expired.refreshToken()));
    }

    @Test
    void rejectsTokensSignedWithDifferentSecretOrUnknownRole() {
        JwtTokenService issuer = new JwtTokenService(
                properties(SECRET, Duration.ofMinutes(15), Duration.ofDays(7))
        );
        JwtTokenService verifier = new JwtTokenService(
                properties("another-bff-jwt-secret-at-least-32-bytes!!", Duration.ofMinutes(15), Duration.ofDays(7))
        );
        JwtTokenService.TokenPair foreign = issuer.issue(
                UUID.randomUUID(),
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        );
        assertThrows(JwtException.class, () -> verifier.accessTokenDecoder().decode(foreign.accessToken()));
        assertThrows(BffUnauthorizedException.class, () -> verifier.parseRefreshToken(foreign.refreshToken()));

        JwtTokenService.TokenPair unknownRole = issuer.issue(
                UUID.randomUUID(),
                "admin",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        );
        assertThrows(JwtException.class, () -> issuer.accessTokenDecoder().decode(unknownRole.accessToken()));
        assertThrows(BffUnauthorizedException.class, () -> issuer.parseRefreshToken(unknownRole.refreshToken()));
    }

    @Test
    void validatesSecretAndTtls() {
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties(null, Duration.ofMinutes(15), Duration.ofDays(7))
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties("   ", Duration.ofMinutes(15), Duration.ofDays(7))
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties("too-short", Duration.ofMinutes(15), Duration.ofDays(7))
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties(SECRET, null, Duration.ofDays(7))
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties(SECRET, Duration.ZERO, Duration.ofDays(7))
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties(SECRET, Duration.ofSeconds(-1), Duration.ofDays(7))
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties(SECRET, Duration.ofMinutes(15), null)
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties(SECRET, Duration.ofMinutes(15), Duration.ZERO)
        ));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService(
                properties(SECRET, Duration.ofMinutes(15), Duration.ofSeconds(-1))
        ));
        assertTrue(new JwtTokenService(properties(SECRET, Duration.ofMinutes(15), Duration.ofDays(7)))
                .accessTtl().isPositive());
    }
}
