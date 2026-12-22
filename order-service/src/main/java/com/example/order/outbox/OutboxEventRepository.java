package com.example.order.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    @Query(value = """
            SELECT *
            FROM outbox_events
            WHERE published_at IS NULL
              AND next_attempt_at <= CURRENT_TIMESTAMP
              AND (claimed_at IS NULL
                   OR claimed_at <= CURRENT_TIMESTAMP - (CAST(:leaseMillis AS BIGINT) * INTERVAL '1 millisecond'))
            ORDER BY created_at, id
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEventEntity> findPendingBatch(
            @Param("batchSize") int batchSize,
            @Param("leaseMillis") long leaseMillis
    );

    @Query("SELECT COUNT(event) FROM OutboxEventEntity event WHERE event.publishedAt IS NULL")
    long countPending();

    @Query("SELECT MIN(event.createdAt) FROM OutboxEventEntity event WHERE event.publishedAt IS NULL")
    Optional<Instant> oldestPendingCreatedAt();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEventEntity event
            SET event.publishedAt = :publishedAt,
                event.claimedAt = NULL,
                event.claimToken = NULL,
                event.lastError = NULL
            WHERE event.id = :id
              AND event.publishedAt IS NULL
              AND event.claimToken = :claimToken
            """)
    int markPublished(
            @Param("id") UUID id,
            @Param("claimToken") UUID claimToken,
            @Param("publishedAt") Instant publishedAt
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEventEntity event
            SET event.attempts = event.attempts + 1,
                event.lastError = :error,
                event.nextAttemptAt = :nextAttemptAt,
                event.claimedAt = NULL,
                event.claimToken = NULL
            WHERE event.id = :id
              AND event.publishedAt IS NULL
              AND event.claimToken = :claimToken
            """)
    int recordFailure(
            @Param("id") UUID id,
            @Param("claimToken") UUID claimToken,
            @Param("error") String error,
            @Param("nextAttemptAt") Instant nextAttemptAt
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM OutboxEventEntity event
            WHERE event.id = :id
              AND event.publishedAt IS NULL
              AND event.claimToken = :claimToken
            """)
    int deleteUnpublished(@Param("id") UUID id, @Param("claimToken") UUID claimToken);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM OutboxEventEntity event
            WHERE event.aggregateId = :aggregateId
              AND event.eventType = :eventType
              AND event.publishedAt IS NULL
            """)
    int deleteUnpublishedByAggregate(
            @Param("aggregateId") UUID aggregateId,
            @Param("eventType") String eventType
    );
}
