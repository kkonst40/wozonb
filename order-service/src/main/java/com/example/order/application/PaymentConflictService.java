package com.example.order.application;

import com.example.order.inbox.PaymentConflictEntity;
import com.example.order.inbox.PaymentConflictRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class PaymentConflictService {

    private final PaymentConflictRepository paymentConflictRepository;

    public PaymentConflictService(PaymentConflictRepository paymentConflictRepository) {
        this.paymentConflictRepository = paymentConflictRepository;
    }

    @Transactional(readOnly = true)
    public PaymentConflictPageResult list(
            boolean resolved,
            PaymentConflictReason reason,
            int page,
            int size
    ) {
        PageRequest pageable = PageRequest.of(page, size);
        Page<PaymentConflictEntity> conflicts = resolved
                ? paymentConflictRepository.searchResolved(reason, pageable)
                : paymentConflictRepository.searchOpen(reason, pageable);
        return new PaymentConflictPageResult(
                conflicts.getContent().stream().map(this::toResult).toList(),
                conflicts.getNumber(),
                conflicts.getSize(),
                conflicts.getTotalElements(),
                conflicts.getTotalPages()
        );
    }

    @Transactional
    public PaymentConflictResult resolve(
            UUID conflictId,
            PaymentConflictResolution resolution,
            String operator,
            String note
    ) {
        if (resolution == null) {
            throw new InvalidPaymentConflictResolutionException("Resolution is required");
        }
        PaymentConflictEntity conflict = paymentConflictRepository.findByIdForUpdate(conflictId)
                .orElseThrow(() -> new PaymentConflictNotFoundException(conflictId));
        if (conflict.getResolvedAt() != null) {
            throw new PaymentConflictResolvedException(conflictId);
        }
        if (resolution == PaymentConflictResolution.REFUND_CONFIRMED
                && conflict.getReason() != PaymentConflictReason.SUCCEEDED_AFTER_CANCELLED) {
            throw new InvalidPaymentConflictResolutionException(
                    "REFUND_CONFIRMED is allowed only for SUCCEEDED_AFTER_CANCELLED"
            );
        }
        conflict.resolve(resolution, operator, note, Instant.now());
        paymentConflictRepository.save(conflict);
        return toResult(conflict);
    }

    private PaymentConflictResult toResult(PaymentConflictEntity conflict) {
        return new PaymentConflictResult(
                conflict.getId(),
                conflict.getEventId(),
                conflict.getOrderId(),
                conflict.getPaymentId(),
                conflict.getReason().name(),
                conflict.getCurrentOrderStatus().name(),
                conflict.getIncomingStatus(),
                conflict.getEventType(),
                conflict.getAmount(),
                conflict.getCurrency(),
                conflict.getDetectedAt(),
                conflict.getResolvedAt(),
                conflict.getResolution(),
                conflict.getResolvedBy(),
                conflict.getNotes()
        );
    }
}
