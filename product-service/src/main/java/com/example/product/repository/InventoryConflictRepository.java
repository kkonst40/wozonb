package com.example.product.repository;

import com.example.product.domain.InventoryConflictEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface InventoryConflictRepository extends JpaRepository<InventoryConflictEntity, UUID> {

    long countByResolvedAtIsNull();
}
