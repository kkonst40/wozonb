package com.example.cart.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record MergeCartRequest(
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
        @NotEmpty @Size(max = 100) List<@NotNull @Valid MergeCartItemRequest> items
) {
}
