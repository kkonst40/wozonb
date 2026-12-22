package com.example.bff.api.dto;

import com.example.bff.upstream.dto.CustomerDto;

public record CustomerAuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        CustomerDto customer
) {
}
