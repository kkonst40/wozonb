package com.example.customer.application;

import java.util.UUID;

public class CustomerNotFoundException extends RuntimeException {

    public CustomerNotFoundException(UUID customerId) {
        super("Customer not found: " + customerId);
    }

    public CustomerNotFoundException(String message) {
        super(message);
    }
}
