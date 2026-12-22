package com.example.bff.api;

import com.example.bff.api.dto.BindPaymentMethodRequest;
import com.example.bff.api.dto.CustomerPaymentMethodResponse;
import com.example.bff.application.WalletService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/payment-methods")
@Validated
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping
    public List<CustomerPaymentMethodResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return walletService.list(customerId(jwt));
    }

    @GetMapping("/{paymentMethodId}")
    public CustomerPaymentMethodResponse get(
            @PathVariable UUID paymentMethodId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return walletService.get(paymentMethodId, customerId(jwt));
    }

    @PostMapping
    public ResponseEntity<CustomerPaymentMethodResponse> bind(
            @Valid @RequestBody BindPaymentMethodRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt
    ) {
        CustomerPaymentMethodResponse result = walletService.bind(
                customerId(jwt),
                request,
                idempotencyKey
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PostMapping("/{paymentMethodId}/default")
    public CustomerPaymentMethodResponse setDefault(
            @PathVariable UUID paymentMethodId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return walletService.setDefault(paymentMethodId, customerId(jwt));
    }

    @DeleteMapping("/{paymentMethodId}")
    public ResponseEntity<Void> revoke(
            @PathVariable UUID paymentMethodId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        walletService.revoke(paymentMethodId, customerId(jwt));
        return ResponseEntity.noContent().build();
    }

    private UUID customerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
