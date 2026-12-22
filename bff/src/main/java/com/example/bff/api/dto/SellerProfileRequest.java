package com.example.bff.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SellerProfileRequest(
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 320) String email
) {
}
