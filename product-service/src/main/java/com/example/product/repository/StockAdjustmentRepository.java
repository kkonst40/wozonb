package com.example.product.repository;

import com.example.product.domain.StockAdjustmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface StockAdjustmentRepository extends JpaRepository<StockAdjustmentEntity, String> {

    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO stock_adjustments (
                idempotency_key, product_id, request_hash, delta, adjustment_type, reason, created_at
            )
            VALUES (:key, :productId, :requestHash, :delta, :type, :reason, :now)
            ON CONFLICT (idempotency_key) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("key") String key,
            @Param("productId") UUID productId,
            @Param("requestHash") String requestHash,
            @Param("delta") int delta,
            @Param("type") String type,
            @Param("reason") String reason,
            @Param("now") Instant now
    );
}
