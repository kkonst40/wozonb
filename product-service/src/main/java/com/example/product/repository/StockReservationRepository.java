package com.example.product.repository;

import com.example.product.domain.ReservationStatus;
import com.example.product.domain.StockReservationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockReservationRepository extends JpaRepository<StockReservationEntity, UUID> {

    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO stock_reservations (
                order_id, status, expires_at, confirmed_late, created_at, updated_at
            )
            VALUES (:orderId, 'ACTIVE', :expiresAt, FALSE, :now, :now)
            ON CONFLICT (order_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("orderId") UUID orderId,
            @Param("expiresAt") Instant expiresAt,
            @Param("now") Instant now
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StockReservationEntity r where r.orderId = :orderId")
    Optional<StockReservationEntity> findLockedById(@Param("orderId") UUID orderId);

    @Query("""
            select r.orderId from StockReservationEntity r
            where r.status = :status and r.expiresAt <= :now
            order by r.expiresAt
            """)
    List<UUID> findExpiredActiveIds(
            @Param("status") ReservationStatus status,
            @Param("now") Instant now,
            Pageable pageable
    );

    long countByStatus(ReservationStatus status);
}
