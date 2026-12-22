package com.example.customer.application;

public record UpdateCustomerCommand(
        String email,
        String name
) {
}
