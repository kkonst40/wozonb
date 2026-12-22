package com.example.customer.repository;

import com.example.customer.domain.CustomerRefreshSessionEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerRefreshSessionRepository
        extends JpaRepository<CustomerRefreshSessionEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CustomerRefreshSessionEntity s where s.tokenId = :tokenId")
    Optional<CustomerRefreshSessionEntity> findByTokenIdForUpdate(@Param("tokenId") UUID tokenId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CustomerRefreshSessionEntity s
            set s.revokedAt = :revokedAt
            where s.customerId = :customerId and s.revokedAt is null
            """)
    int revokeAllByCustomerId(
            @Param("customerId") UUID customerId,
            @Param("revokedAt") Instant revokedAt
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CustomerRefreshSessionEntity s
            set s.revokedAt = :revokedAt
            where s.customerId = :customerId
              and s.sessionId = :sessionId
              and s.revokedAt is null
            """)
    int revokeAllByCustomerIdAndSessionId(
            @Param("customerId") UUID customerId,
            @Param("sessionId") UUID sessionId,
            @Param("revokedAt") Instant revokedAt
    );

    boolean existsByCustomerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
            UUID customerId,
            UUID sessionId,
            long authVersion,
            Instant now
    );
}
