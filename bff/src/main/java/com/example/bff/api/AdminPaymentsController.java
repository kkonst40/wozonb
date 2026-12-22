package com.example.bff.api;

import com.example.bff.security.SessionService;
import com.example.bff.upstream.PaymentClient;
import com.example.bff.upstream.dto.ManualReconciliationQueueItemDto;
import com.example.bff.upstream.dto.ManualReconciliationResultDto;
import com.example.bff.upstream.dto.PaymentPageDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/payments")
@Validated
public class AdminPaymentsController {

    private final PaymentClient paymentClient;
    private final SessionService sessionService;

    public AdminPaymentsController(PaymentClient paymentClient, SessionService sessionService) {
        this.paymentClient = paymentClient;
        this.sessionService = sessionService;
    }

    @GetMapping
    public PaymentPageDto list(
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return paymentClient.listPayments(customerId, status, page, size);
    }

    @GetMapping("/manual-reconciliation")
    public List<ManualReconciliationQueueItemDto> manualQueue(
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return paymentClient.manualQueue(limit);
    }

    @PostMapping("/{paymentId}/manual-reconciliation")
    public ManualReconciliationResultDto reconcile(
            @PathVariable UUID paymentId,
            @RequestBody(required = false) JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return paymentClient.manualReconcile(paymentId, body == null ? Map.of() : body);
    }
}
