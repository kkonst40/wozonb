package com.example.order.inventory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class InventoryConfiguration {

    @Bean
    @Primary
    InventoryReservationClient inventoryReservationClient(
            @Value("${app.inventory.mode:http}") String mode,
            @Value("${app.inventory.allow-stub:false}") boolean allowStub,
            @Qualifier("stubInventoryReservationClient")
            InventoryReservationClient stubInventoryReservationClient,
            @Qualifier("httpInventoryReservationClient")
            InventoryReservationClient httpInventoryReservationClient
    ) {
        return switch (mode) {
            case "stub" -> {
                if (!allowStub) {
                    throw new IllegalStateException(
                            "Inventory stub is allowed only in local/test environments"
                    );
                }
                yield stubInventoryReservationClient;
            }
            case "http" -> httpInventoryReservationClient;
            default -> throw new IllegalArgumentException(
                    "Unsupported app.inventory.mode: " + mode + " (expected stub or http)"
            );
        };
    }
}
