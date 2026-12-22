package com.example.product.repository;

import com.example.product.domain.ProductStockEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductStockRepository extends JpaRepository<ProductStockEntity, UUID> {

    List<ProductStockEntity> findAllByProductIdIn(Collection<UUID> productIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ProductStockEntity s where s.productId in :productIds order by s.productId")
    List<ProductStockEntity> lockAllByProductIdIn(@Param("productIds") Collection<UUID> productIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ProductStockEntity s where s.productId = :productId")
    Optional<ProductStockEntity> lockByProductId(@Param("productId") UUID productId);

    @Modifying(flushAutomatically = true)
    @Query("""
            update ProductStockEntity s
            set s.lowStockThreshold = :threshold, s.updatedAt = :now
            where s.productId = :productId
            """)
    int updateLowStockThreshold(
            @Param("productId") UUID productId,
            @Param("threshold") Integer threshold,
            @Param("now") Instant now
    );
}
