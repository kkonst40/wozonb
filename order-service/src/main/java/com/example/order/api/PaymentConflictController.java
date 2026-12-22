package com.example.order.api;

import com.example.order.api.dto.PaymentConflictPageResponse;
import com.example.order.api.dto.PaymentConflictResponse;
import com.example.order.api.dto.ResolvePaymentConflictRequest;
import com.example.order.application.PaymentConflictReason;
import com.example.order.application.PaymentConflictService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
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
public class PaymentConflictController {

    private final PaymentConflictService paymentConflictService;
    private final PaymentConflictMapper paymentConflictMapper;

    public PaymentConflictController(
            PaymentConflictService paymentConflictService,
            PaymentConflictMapper paymentConflictMapper
    ) {
        this.paymentConflictService = paymentConflictService;
        this.paymentConflictMapper = paymentConflictMapper;
    }

    @GetMapping
    public PaymentConflictPageResponse list(
            @RequestParam(defaultValue = "false") boolean resolved,
            @RequestParam(required = false) PaymentConflictReason reason,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return paymentConflictMapper.toResponse(
                paymentConflictService.list(resolved, reason, page, size)
        );
    }

    @PostMapping("/{conflictId}/resolve")
    public PaymentConflictResponse resolve(
            @PathVariable UUID conflictId,
            @Valid @RequestBody ResolvePaymentConflictRequest request
    ) {
        return paymentConflictMapper.toResponse(paymentConflictService.resolve(
                conflictId,
                request.resolution(),
                request.operator(),
                request.note()
        ));
    }
}
