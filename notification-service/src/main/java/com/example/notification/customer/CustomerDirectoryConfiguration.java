package com.example.notification.customer;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class CustomerDirectoryConfiguration {

    @Bean
    @Primary
    CustomerDirectory customerDirectory(
            @Value("${app.customer.mode:http}") String mode,
            @Value("${app.customer.allow-synthetic:false}") boolean allowSynthetic,
            @Qualifier("stubCustomerDirectory") CustomerDirectory stubCustomerDirectory,
            @Qualifier("httpCustomerDirectory") CustomerDirectory httpCustomerDirectory
    ) {
        return switch (mode) {
            case "stub" -> {
                if (!allowSynthetic) {
                    throw new IllegalStateException(
                            "Synthetic customer contacts are allowed only in local/test environments"
                    );
                }
                yield stubCustomerDirectory;
            }
            case "http" -> httpCustomerDirectory;
            default -> throw new IllegalArgumentException(
                    "Unsupported app.customer.mode: " + mode + " (expected stub or http)"
            );
        };
    }
}
