package com.example.payment.api;

import com.example.payment.api.dto.CreatePaymentMethodRequest;
import com.example.payment.api.dto.ConfirmPaymentMethodRequest;
import com.example.payment.api.dto.PaymentMethodResponse;
import com.example.payment.application.PaymentMethodService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/payment-methods")
public class PaymentMethodController {

    private final PaymentMethodService paymentMethodService;

    public PaymentMethodController(PaymentMethodService paymentMethodService) {
        this.paymentMethodService = paymentMethodService;
    }

    @PostMapping
    public ResponseEntity<PaymentMethodResponse> bind(
            @Valid @RequestBody CreatePaymentMethodRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            HttpServletRequest servletRequest
    ) {
        PaymentMethodResponse response = paymentMethodService.bind(
                request,
                idempotencyKey,
                servletRequest.getRemoteAddr(),
                servletRequest.getHeader("User-Agent")
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/{paymentMethodId}/confirm")
    public PaymentMethodResponse confirm(
            @PathVariable UUID paymentMethodId,
            @RequestParam UUID customerId,
            @RequestBody(required = false) ConfirmPaymentMethodRequest request
    ) {
        return paymentMethodService.confirm(
                paymentMethodId,
                customerId,
                request == null ? null : request.challengeId()
        );
    }

    @GetMapping("/{paymentMethodId}")
    public PaymentMethodResponse get(
            @PathVariable UUID paymentMethodId,
            @RequestParam UUID customerId
    ) {
        return paymentMethodService.get(paymentMethodId, customerId);
    }

    @GetMapping
    public List<PaymentMethodResponse> list(@RequestParam UUID customerId) {
        return paymentMethodService.list(customerId);
    }

    @PostMapping("/{paymentMethodId}/default")
    public PaymentMethodResponse setDefault(
            @PathVariable UUID paymentMethodId,
            @RequestParam UUID customerId
    ) {
        return paymentMethodService.setDefault(paymentMethodId, customerId);
    }

    @DeleteMapping("/{paymentMethodId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(
            @PathVariable UUID paymentMethodId,
            @RequestParam UUID customerId
    ) {
        paymentMethodService.revoke(paymentMethodId, customerId);
    }
}
