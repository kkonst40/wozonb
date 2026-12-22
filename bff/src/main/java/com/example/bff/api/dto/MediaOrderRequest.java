package com.example.bff.api.dto;

import java.util.List;
import java.util.UUID;

public record MediaOrderRequest(List<UUID> mediaIds) {
}
