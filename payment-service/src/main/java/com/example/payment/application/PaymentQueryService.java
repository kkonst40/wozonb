package com.example.payment.application;

import com.example.payment.domain.PaymentStatus;
import com.example.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class PaymentQueryService {

    private final PaymentRepository paymentRepository;

    public PaymentQueryService(PaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    @Transactional(readOnly = true)
    public PaymentView getById(UUID paymentId) {
        return paymentRepository.findViewByPaymentId(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
    }

    @Transactional(readOnly = true)
    public PaymentView getByOrderId(UUID orderId) {
        return paymentRepository.findViewByOrderId(orderId)
                .orElseThrow(() -> new PaymentNotFoundException(
                        "Payment for order " + orderId + " was not found"
                ));
    }

    @Transactional(readOnly = true)
    public PaymentPageResult list(UUID customerId, PaymentStatus status, int page, int size) {
        long total = paymentRepository.countPaymentViews(customerId, status);
        List<PaymentView> items = total == 0
                ? List.of()
                : paymentRepository.findPaymentViews(customerId, status, size, (long) page * size);
        int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
        return new PaymentPageResult(items, page, size, total, totalPages);
    }

    public record PaymentPageResult(
            List<PaymentView> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }
}
