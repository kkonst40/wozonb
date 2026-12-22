package com.example.seller.repository;

import com.example.seller.domain.SellerEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SellerRepository extends JpaRepository<SellerEntity, UUID> {

    boolean existsByEmail(String email);

    Optional<SellerEntity> findByEmail(String email);
}
