package com.example.payment.gateway;

public record PaymentGatewayResult(
        Status status,
        String gatewayReference,
        String gatewayPaymentId,
        String authorizationCode,
        String declineCode,
        String networkTransactionId,
        CardDetails card,
        String threeDsStatus
) {

    public PaymentGatewayResult(Status status, String gatewayReference) {
        this(status, gatewayReference, null, null, null, null, null, null);
    }

    public enum Status {
        APPROVED,
        DECLINED
    }
}
