package com.example.bff.security;

import com.example.bff.application.BffUnauthorizedException;
import com.example.bff.config.BffProperties;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class JwtTokenService {

    public static final String ISSUER = "bff";
    public static final String ACCESS_TOKEN_TYPE = "access";
    public static final String REFRESH_TOKEN_TYPE = "refresh";
    public static final Set<String> ROLES = Set.of("customer", "seller");

    private static final int MIN_SECRET_BYTES = 32;

    private final JwtEncoder encoder;
    private final JwtDecoder accessDecoder;
    private final JwtDecoder refreshDecoder;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public JwtTokenService(BffProperties properties) {
        String rawSecret = properties.jwtSecret();
        if (rawSecret == null || rawSecret.isBlank()) {
            throw new IllegalArgumentException("BFF JWT secret must not be blank");
        }
        byte[] secretBytes = rawSecret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("BFF JWT secret must be at least 32 bytes");
        }
        if (properties.accessTokenTtl() == null || properties.accessTokenTtl().isNegative()
                || properties.accessTokenTtl().isZero()) {
            throw new IllegalArgumentException("BFF access token TTL must be positive");
        }
        if (properties.refreshTokenTtl() == null || properties.refreshTokenTtl().isNegative()
                || properties.refreshTokenTtl().isZero()) {
            throw new IllegalArgumentException("BFF refresh token TTL must be positive");
        }
        SecretKey secretKey = new SecretKeySpec(secretBytes, "HmacSHA256");
        this.encoder = NimbusJwtEncoder.withSecretKey(secretKey)
                .algorithm(MacAlgorithm.HS256)
                .build();
        this.accessDecoder = decoder(secretKey, ACCESS_TOKEN_TYPE);
        this.refreshDecoder = decoder(secretKey, REFRESH_TOKEN_TYPE);
        this.accessTtl = properties.accessTokenTtl();
        this.refreshTtl = properties.refreshTokenTtl();
    }

    public JwtDecoder accessTokenDecoder() {
        return accessDecoder;
    }

    public Duration accessTtl() {
        return accessTtl;
    }

    public Duration refreshTtl() {
        return refreshTtl;
    }

    public Instant refreshExpiresAt(Instant now) {
        return now.plus(refreshTtl);
    }

    public TokenPair issue(
            UUID subjectId,
            String role,
            UUID sessionId,
            UUID refreshTokenId,
            long authVersion,
            Instant now
    ) {
        String accessToken = encode(ACCESS_TOKEN_TYPE, subjectId, role, sessionId, authVersion, now, now.plus(accessTtl), UUID.randomUUID().toString());
        String refreshToken = encode(REFRESH_TOKEN_TYPE, subjectId, role, sessionId, authVersion, now, now.plus(refreshTtl), refreshTokenId.toString());
        return new TokenPair(accessToken, refreshToken, accessTtl.toSeconds());
    }

    public RefreshClaims parseRefreshToken(String token) {
        if (token == null || token.isBlank()) {
            throw new BffUnauthorizedException("Refresh token is required");
        }
        Jwt jwt;
        try {
            jwt = refreshDecoder.decode(token);
        } catch (JwtException exception) {
            throw new BffUnauthorizedException("Refresh token is invalid or expired");
        }
        try {
            UUID subjectId = UUID.fromString(jwt.getSubject());
            UUID sessionId = UUID.fromString(jwt.getClaimAsString("sid"));
            UUID tokenId = UUID.fromString(jwt.getId());
            String role = jwt.getClaimAsString("role");
            Number version = jwt.getClaim("ver");
            if (role == null || !ROLES.contains(role) || version == null) {
                throw new IllegalArgumentException("Missing auth claims");
            }
            return new RefreshClaims(subjectId, role, sessionId, tokenId, version.longValue());
        } catch (RuntimeException exception) {
            throw new BffUnauthorizedException("Refresh token is invalid or expired");
        }
    }

    private String encode(
            String tokenType,
            UUID subjectId,
            String role,
            UUID sessionId,
            long authVersion,
            Instant issuedAt,
            Instant expiresAt,
            String tokenId
    ) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(subjectId.toString())
                .id(tokenId)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("role", role)
                .claim("typ", tokenType)
                .claim("sid", sessionId.toString())
                .claim("ver", authVersion)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private JwtDecoder decoder(SecretKey secretKey, String expectedType) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                jwt -> validateTypeAndRole(jwt, expectedType)
        ));
        return decoder;
    }

    private OAuth2TokenValidatorResult validateTypeAndRole(Jwt jwt, String expectedType) {
        String tokenType = jwt.getClaimAsString("typ");
        String role = jwt.getClaimAsString("role");
        if (!expectedType.equals(tokenType)) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error(
                    "invalid_token",
                    "Unexpected token type",
                    null
            ));
        }
        if (role == null || !ROLES.contains(role)) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error(
                    "invalid_token",
                    "Unknown role",
                    null
            ));
        }
        return OAuth2TokenValidatorResult.success();
    }

    public record TokenPair(String accessToken, String refreshToken, long expiresIn) {
    }

    public record RefreshClaims(
            UUID subjectId,
            String role,
            UUID sessionId,
            UUID tokenId,
            long authVersion
    ) {
    }
}
