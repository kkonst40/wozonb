package com.example.order.inbox;

import com.example.order.application.PaymentConflictReason;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PaymentConflictRepository extends JpaRepository<PaymentConflictEntity, UUID> {

    long countByResolvedAtIsNull();

    @Query(
            value = """
                    SELECT conflict
                    FROM PaymentConflictEntity conflict
                    WHERE conflict.resolvedAt IS NULL
                      AND (:reason IS NULL OR conflict.reason = :reason)
                    ORDER BY conflict.detectedAt DESC, conflict.id ASC
                    """,
            countQuery = """
                    SELECT COUNT(conflict)
                    FROM PaymentConflictEntity conflict
                    WHERE conflict.resolvedAt IS NULL
                      AND (:reason IS NULL OR conflict.reason = :reason)
                    """
    )
    Page<PaymentConflictEntity> searchOpen(
            @Param("reason") PaymentConflictReason reason,
            Pageable pageable
    );

    @Query(
            value = """
                    SELECT conflict
                    FROM PaymentConflictEntity conflict
                    WHERE conflict.resolvedAt IS NOT NULL
                      AND (:reason IS NULL OR conflict.reason = :reason)
                    ORDER BY conflict.detectedAt DESC, conflict.id ASC
                    """,
            countQuery = """
                    SELECT COUNT(conflict)
                    FROM PaymentConflictEntity conflict
                    WHERE conflict.resolvedAt IS NOT NULL
                      AND (:reason IS NULL OR conflict.reason = :reason)
                    """
    )
    Page<PaymentConflictEntity> searchResolved(
            @Param("reason") PaymentConflictReason reason,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT conflict FROM PaymentConflictEntity conflict WHERE conflict.id = :id")
    Optional<PaymentConflictEntity> findByIdForUpdate(@Param("id") UUID id);
}
