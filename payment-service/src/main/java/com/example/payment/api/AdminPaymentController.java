package com.example.payment.api;

import com.example.payment.api.dto.ManualReconciliationQueueResponse;
import com.example.payment.api.dto.ManualReconciliationRequest;
import com.example.payment.api.dto.ManualReconciliationResponse;
import com.example.payment.application.ManualPaymentReconciliationService;
import com.example.payment.application.ManualReconciliationQueueItem;
import com.example.payment.application.ManualReconciliationResult;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/payments")
public class AdminPaymentController {

    private static final int MAX_QUEUE_LIMIT = 200;

    private final ManualPaymentReconciliationService manualReconciliationService;

    public AdminPaymentController(ManualPaymentReconciliationService manualReconciliationService) {
        this.manualReconciliationService = manualReconciliationService;
    }

    @GetMapping("/manual-reconciliation")
    public List<ManualReconciliationQueueResponse> queue(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "50") int limit
    ) {
        requireBearer(authorization);
        int boundedLimit = Math.max(1, Math.min(limit, MAX_QUEUE_LIMIT));
        return manualReconciliationService.queue(boundedLimit).stream()
                .map(this::toQueueResponse)
                .toList();
    }

    @PostMapping("/{paymentId}/manual-reconciliation")
    public ResponseEntity<ManualReconciliationResponse> reconcile(
            @PathVariable UUID paymentId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) ManualReconciliationRequest request
    ) {
        requireBearer(authorization);
        ManualReconciliationRequest safeRequest = request == null
                ? new ManualReconciliationRequest(null, null, null)
                : request;
        ManualReconciliationResult result = manualReconciliationService.reconcile(
                paymentId,
                safeRequest.mode(),
                safeRequest.operator(),
                safeRequest.note()
        );
        return ResponseEntity.ok(toResponse(result));
    }

    private void requireBearer(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new AdminUnauthorizedException(
                    "Authorization header with Bearer scheme is required"
            );
        }
    }

    private ManualReconciliationResponse toResponse(ManualReconciliationResult result) {
        return new ManualReconciliationResponse(
                result.paymentId(),
                result.orderId(),
                result.status(),
                result.outcome(),
                result.manualRetryCount(),
                result.manualReconciliationSince(),
                result.amount(),
                result.currency(),
                result.lastError(),
                result.createdAt()
        );
    }

    private ManualReconciliationQueueResponse toQueueResponse(ManualReconciliationQueueItem item) {
        return new ManualReconciliationQueueResponse(
                item.paymentId(),
                item.orderId(),
                item.status(),
                item.attemptCount(),
                item.reconciliationAttemptCount(),
                item.manualRetryCount(),
                item.manualReconciliationSince(),
                item.amount(),
                item.currency(),
                item.lastError(),
                item.createdAt()
        );
    }
}
