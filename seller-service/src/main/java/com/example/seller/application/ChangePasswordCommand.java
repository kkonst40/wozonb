package com.example.seller.application;

public record ChangePasswordCommand(String currentPassword, String newPassword) {
}
