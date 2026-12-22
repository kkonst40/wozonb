package com.example.customer.api.dto;

public record AuthenticateCustomerRequest(
        String email,
        String password
) {
}
