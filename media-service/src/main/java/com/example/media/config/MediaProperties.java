package com.example.media.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.media")
public record MediaProperties(
        String serviceToken,
        long maxFileBytes,
        long maxImagePixels,
        int maxProductImages,
        int maxBannerImages,
        Minio minio
) {
    public record Minio(
            String endpoint,
            String accessKey,
            String secretKey,
            String bucket
    ) {
    }
}
