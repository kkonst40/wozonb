package com.example.seller.repository;

import com.example.seller.domain.SellerRefreshSessionEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SellerRefreshSessionRepository
        extends JpaRepository<SellerRefreshSessionEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SellerRefreshSessionEntity s where s.tokenId = :tokenId")
    Optional<SellerRefreshSessionEntity> findByTokenIdForUpdate(@Param("tokenId") UUID tokenId);

    Optional<SellerRefreshSessionEntity> findByTokenId(UUID tokenId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update SellerRefreshSessionEntity s
            set s.revokedAt = :now
            where s.sellerId = :sellerId and s.revokedAt is null
            """)
    int revokeAllBySellerId(@Param("sellerId") UUID sellerId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update SellerRefreshSessionEntity s
            set s.revokedAt = :now
            where s.sellerId = :sellerId
              and s.sessionId = :sessionId
              and s.revokedAt is null
            """)
    int revokeAllBySellerIdAndSessionId(
            @Param("sellerId") UUID sellerId,
            @Param("sessionId") UUID sessionId,
            @Param("now") Instant now
    );

    boolean existsBySellerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
            UUID sellerId,
            UUID sessionId,
            long authVersion,
            Instant now
    );
}
