package com.example.customer.application;

public record ChangePasswordCommand(
        String currentPassword,
        String newPassword
) {
}
