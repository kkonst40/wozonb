package com.example.customer.api.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateCustomerRequest(
        @NotBlank
        String email,
        String name,
        String password
) {
}
