package com.example.bff.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "app.bff")
public record BffProperties(
        String sessionSecret,
        Duration sessionTtl,
        boolean cookieSecure,
        String adminToken,
        List<String> allowedOrigins,
        String mandateTermsVersion,
        String jwtSecret,
        Duration accessTokenTtl,
        Duration refreshTokenTtl
) {
}
