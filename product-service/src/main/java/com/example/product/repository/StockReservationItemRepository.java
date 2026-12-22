package com.example.product.repository;

import com.example.product.domain.StockReservationItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StockReservationItemRepository extends JpaRepository<StockReservationItemEntity, UUID> {

    List<StockReservationItemEntity> findAllByOrderIdOrderByProductId(UUID orderId);
}
