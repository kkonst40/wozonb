package com.example.product.repository;

import com.example.product.domain.ProcessedPaymentEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProcessedPaymentEventRepository extends JpaRepository<ProcessedPaymentEventEntity, UUID> {

    long countByOrderId(UUID orderId);
}
