package com.example.customer.api.dto;

public record ChangePasswordRequest(
        String currentPassword,
        String newPassword
) {
}
