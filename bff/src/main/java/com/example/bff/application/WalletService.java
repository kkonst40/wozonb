package com.example.bff.application;

import com.example.bff.api.dto.BindPaymentMethodRequest;
import com.example.bff.api.dto.CustomerPaymentMethodResponse;
import com.example.bff.config.BffProperties;
import com.example.bff.upstream.PaymentClient;
import com.example.bff.upstream.dto.PaymentMethodDto;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class WalletService {

    private final PaymentClient paymentClient;
    private final BffProperties properties;

    public WalletService(PaymentClient paymentClient, BffProperties properties) {
        this.paymentClient = paymentClient;
        this.properties = properties;
    }

    public List<CustomerPaymentMethodResponse> list(UUID customerId) {
        return paymentClient.listMethods(customerId).stream()
                .map(CustomerViewMapper::paymentMethod)
                .toList();
    }

    public CustomerPaymentMethodResponse get(UUID paymentMethodId, UUID customerId) {
        return CustomerViewMapper.paymentMethod(paymentClient.getMethod(paymentMethodId, customerId));
    }

    public CustomerPaymentMethodResponse bind(
            UUID customerId,
            BindPaymentMethodRequest request,
            String idempotencyKey
    ) {
        String key = IdempotencyKeys.require(idempotencyKey);
        String termsVersion = properties.mandateTermsVersion();
        PaymentMethodDto bound = paymentClient.bind(
                new BindPaymentMethodBody(
                        customerId,
                        request.providerPaymentMethodId().trim(),
                        new MandateTerms("UNSCHEDULED", termsVersion)
                ),
                key
        );
        return CustomerViewMapper.paymentMethod(bound);
    }

    public CustomerPaymentMethodResponse setDefault(UUID paymentMethodId, UUID customerId) {
        return CustomerViewMapper.paymentMethod(
                paymentClient.setDefault(paymentMethodId, customerId)
        );
    }

    public void revoke(UUID paymentMethodId, UUID customerId) {
        paymentClient.revoke(paymentMethodId, customerId);
    }

    private record BindPaymentMethodBody(
            UUID customerId,
            String providerPaymentMethodId,
            MandateTerms mandate
    ) {
    }

    private record MandateTerms(String type, String termsVersion) {
    }
}
