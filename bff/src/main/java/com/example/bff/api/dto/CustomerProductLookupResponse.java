package com.example.bff.api.dto;

import java.util.List;

public record CustomerProductLookupResponse(
        List<CustomerProductResponse> items
) {
}
