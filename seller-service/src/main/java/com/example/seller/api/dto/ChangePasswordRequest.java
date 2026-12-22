package com.example.seller.api.dto;

public record ChangePasswordRequest(String currentPassword, String newPassword) {
}
