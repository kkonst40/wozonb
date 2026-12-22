package com.example.order.repository;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    @EntityGraph(attributePaths = "items")
    Optional<OrderEntity> findWithItemsById(UUID id);

    @EntityGraph(attributePaths = "items")
    Optional<OrderEntity> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    @Query("""
            SELECT o
            FROM OrderEntity o
            WHERE (:customerId IS NULL OR o.customerId = :customerId)
              AND (:status IS NULL OR o.status = :status)
            ORDER BY o.createdAt DESC, o.id ASC
            """)
    Page<OrderEntity> search(
            @Param("customerId") UUID customerId,
            @Param("status") OrderStatus status,
            Pageable pageable
    );

    @Query(
            value = """
                    SELECT o
                    FROM OrderEntity o
                    WHERE EXISTS (
                        SELECT i
                        FROM OrderItemEntity i
                        WHERE i.order = o AND i.sellerId = :sellerId
                    )
                      AND (:status IS NULL OR o.status = :status)
                    ORDER BY o.createdAt DESC, o.id ASC
                    """,
            countQuery = """
                    SELECT COUNT(o)
                    FROM OrderEntity o
                    WHERE EXISTS (
                        SELECT i
                        FROM OrderItemEntity i
                        WHERE i.order = o AND i.sellerId = :sellerId
                    )
                      AND (:status IS NULL OR o.status = :status)
                    """
    )
    Page<OrderEntity> searchBySeller(
            @Param("sellerId") UUID sellerId,
            @Param("status") OrderStatus status,
            Pageable pageable
    );

    @Query(value = """
            SELECT o.currency AS currency,
                   o.status AS status,
                   COALESCE(SUM(oi.unit_price * oi.quantity), 0) AS amount,
                   COUNT(DISTINCT o.id) AS order_count
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            WHERE oi.seller_id = :sellerId
            GROUP BY o.currency, o.status
            ORDER BY o.currency ASC, o.status ASC
            """, nativeQuery = true)
    List<Object[]> aggregateSellerRevenue(@Param("sellerId") UUID sellerId);

    @Query("SELECT o.status FROM OrderEntity o WHERE o.id = :id")
    Optional<OrderStatus> findStatusById(@Param("id") UUID id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OrderEntity o
            SET o.status = :target,
                o.updatedAt = :now
            WHERE o.id = :id AND o.status = :pending
            """)
    int transitionIfPending(
            @Param("id") UUID id,
            @Param("pending") OrderStatus pending,
            @Param("target") OrderStatus target,
            @Param("now") Instant now
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OrderEntity o
            SET o.status = :target,
                o.cancellationReason = :reason,
                o.updatedAt = :now
            WHERE o.id = :id AND o.status = :pending
            """)
    int transitionIfPendingWithReason(
            @Param("id") UUID id,
            @Param("pending") OrderStatus pending,
            @Param("target") OrderStatus target,
            @Param("reason") String reason,
            @Param("now") Instant now
    );

    @Query(value = """
            SELECT id
            FROM orders
            WHERE status = 'PENDING'
              AND created_at <= :cutoff
            ORDER BY created_at
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findPendingIdsCreatedBefore(
            @Param("cutoff") Instant cutoff,
            @Param("batchSize") int batchSize
    );

}
