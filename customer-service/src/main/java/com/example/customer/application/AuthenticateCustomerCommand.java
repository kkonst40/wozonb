package com.example.customer.application;

public record AuthenticateCustomerCommand(
        String email,
        String password
) {
}
