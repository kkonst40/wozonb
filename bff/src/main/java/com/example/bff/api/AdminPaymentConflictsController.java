package com.example.bff.api;

import com.example.bff.api.dto.ResolvePaymentConflictRequest;
import com.example.bff.security.SessionService;
import com.example.bff.upstream.OrderClient;
import com.example.bff.upstream.dto.PaymentConflictDto;
import com.example.bff.upstream.dto.PaymentConflictPageDto;
import jakarta.validation.Valid;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/payment-conflicts")
@Validated
public class AdminPaymentConflictsController {

    private final OrderClient orderClient;
    private final SessionService sessionService;

    public AdminPaymentConflictsController(
            OrderClient orderClient,
            SessionService sessionService
    ) {
        this.orderClient = orderClient;
        this.sessionService = sessionService;
    }

    @GetMapping
    public PaymentConflictPageDto list(
            @RequestParam(defaultValue = "false") boolean resolved,
            @RequestParam(required = false) String reason,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return orderClient.listPaymentConflicts(resolved, reason, page, size);
    }

    @PostMapping("/{conflictId}/resolve")
    public PaymentConflictDto resolve(
            @PathVariable UUID conflictId,
            @Valid @RequestBody ResolvePaymentConflictRequest request,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return orderClient.resolvePaymentConflict(conflictId, request);
    }
}
