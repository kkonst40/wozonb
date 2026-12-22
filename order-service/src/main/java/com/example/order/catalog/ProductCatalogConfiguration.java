package com.example.order.catalog;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class ProductCatalogConfiguration {

    @Bean
    @Primary
    ProductCatalog productCatalog(
            @Value("${app.catalog.mode:http}") String mode,
            @Value("${app.catalog.allow-stub:false}") boolean allowStub,
            @Qualifier("stubProductCatalog") ProductCatalog stubProductCatalog,
            @Qualifier("httpProductCatalog") ProductCatalog httpProductCatalog
    ) {
        return switch (mode) {
            case "stub" -> {
                if (!allowStub) {
                    throw new IllegalStateException(
                            "Product catalog stub is allowed only in local/test environments"
                    );
                }
                yield stubProductCatalog;
            }
            case "http" -> httpProductCatalog;
            default -> throw new IllegalArgumentException(
                    "Unsupported app.catalog.mode: " + mode + " (expected stub or http)"
            );
        };
    }
}
