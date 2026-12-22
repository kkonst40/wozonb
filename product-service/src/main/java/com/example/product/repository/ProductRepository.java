package com.example.product.repository;

import com.example.product.domain.ProductEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface ProductRepository extends JpaRepository<ProductEntity, UUID>, JpaSpecificationExecutor<ProductEntity> {

    boolean existsBySku(String sku);

    Page<ProductEntity> findAllByActive(boolean active, Pageable pageable);

    Page<ProductEntity> findAllBySellerId(UUID sellerId, Pageable pageable);

    Page<ProductEntity> findAllBySellerIdAndActive(UUID sellerId, boolean active, Pageable pageable);
}
