package com.example.product.seller;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class SellerDirectoryConfiguration {

    @Bean
    @Primary
    SellerDirectoryClient sellerDirectoryClient(
            @Value("${app.seller-directory.mode:http}") String mode,
            @Value("${app.seller-directory.allow-stub:false}") boolean allowStub,
            @Qualifier("stubSellerDirectoryClient") SellerDirectoryClient stubSellerDirectoryClient,
            @Qualifier("httpSellerDirectoryClient") SellerDirectoryClient httpSellerDirectoryClient
    ) {
        return switch (mode) {
            case "stub" -> {
                if (!allowStub) {
                    throw new IllegalStateException(
                            "Seller directory stub is allowed only in local/test environments"
                    );
                }
                yield stubSellerDirectoryClient;
            }
            case "http" -> httpSellerDirectoryClient;
            default -> throw new IllegalArgumentException(
                    "Unsupported app.seller-directory.mode: " + mode + " (expected stub or http)"
            );
        };
    }
}
