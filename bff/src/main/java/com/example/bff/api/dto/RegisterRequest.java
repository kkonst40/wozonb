package com.example.bff.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Size(max = 320) String email,
        @Size(max = 200) String name,
        @NotBlank @Size(min = 6, max = 72) String password
) {
}
