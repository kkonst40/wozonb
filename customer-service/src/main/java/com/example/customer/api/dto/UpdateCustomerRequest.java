package com.example.customer.api.dto;

import jakarta.validation.constraints.NotBlank;

public record UpdateCustomerRequest(
        @NotBlank
        String email,
        String name
) {
}
