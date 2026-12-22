package com.example.notification.customer;

import java.util.UUID;

public record CustomerContact(
        UUID customerId,
        String email
) {
}
