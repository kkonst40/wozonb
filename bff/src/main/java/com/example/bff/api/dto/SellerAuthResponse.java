package com.example.bff.api.dto;

import com.example.bff.upstream.dto.SellerDto;

public record SellerAuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        SellerDto seller
) {
}
