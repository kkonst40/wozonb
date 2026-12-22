package com.example.customer.application;

public record CreateCustomerCommand(
        String email,
        String name,
        String password
) {
}
