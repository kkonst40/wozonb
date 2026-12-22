package com.example.seller.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateSellerRequest(
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 320) String email,
        String password
) {
}
