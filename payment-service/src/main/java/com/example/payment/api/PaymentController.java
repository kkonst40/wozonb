package com.example.payment.api;

import com.example.payment.api.dto.PaymentPageResponse;
import com.example.payment.api.dto.PaymentResponse;
import com.example.payment.application.PaymentQueryService;
import com.example.payment.application.PaymentView;
import com.example.payment.domain.PaymentStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
@Validated
public class PaymentController {

    private final PaymentQueryService paymentQueryService;

    public PaymentController(PaymentQueryService paymentQueryService) {
        this.paymentQueryService = paymentQueryService;
    }

    @GetMapping("/{paymentId}")
    public PaymentResponse get(@PathVariable UUID paymentId) {
        return toResponse(paymentQueryService.getById(paymentId));
    }

    @GetMapping("/by-order/{orderId}")
    public PaymentResponse getByOrder(@PathVariable UUID orderId) {
        return toResponse(paymentQueryService.getByOrderId(orderId));
    }

    @GetMapping
    public PaymentPageResponse list(
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        PaymentQueryService.PaymentPageResult result =
                paymentQueryService.list(customerId, status, page, size);
        return new PaymentPageResponse(
                result.items().stream().map(this::toResponse).toList(),
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }

    private PaymentResponse toResponse(PaymentView view) {
        return new PaymentResponse(
                view.paymentId(),
                view.orderId(),
                view.customerId(),
                view.status(),
                view.amount(),
                view.currency(),
                view.paymentMethodId(),
                view.cardBrand(),
                view.cardLast4(),
                view.declineCode(),
                view.lastError(),
                view.gatewayReference(),
                view.attemptCount(),
                view.reconciliationAttemptCount(),
                view.manualRetryCount(),
                view.manualReconciliationSince(),
                view.createdAt(),
                view.completedAt()
        );
    }
}
