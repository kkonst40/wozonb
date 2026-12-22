package com.example.payment.api.dto;

import com.example.payment.application.ManualReconciliationMode;

public record ManualReconciliationRequest(
        ManualReconciliationMode mode,
        String operator,
        String note
) {
}
