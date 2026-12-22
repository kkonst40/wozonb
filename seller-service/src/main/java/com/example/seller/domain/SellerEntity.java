package com.example.seller.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "sellers")
public class SellerEntity {

    @Id
    @Column(name = "seller_id", nullable = false)
    private UUID sellerId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, unique = true, length = 320)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 60)
    private String passwordHash;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SellerEntity() {
    }

    public SellerEntity(
            UUID sellerId,
            String name,
            String email,
            String passwordHash,
            Instant createdAt
    ) {
        this.sellerId = sellerId;
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
        this.authVersion = 0L;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public void update(String name, String email, Instant updatedAt) {
        this.name = name;
        this.email = email;
        this.updatedAt = updatedAt;
    }

    public void changePassword(String passwordHash, Instant updatedAt) {
        this.passwordHash = passwordHash;
        this.authVersion = this.authVersion + 1L;
        this.updatedAt = updatedAt;
    }

    public UUID getSellerId() {
        return sellerId;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public long getAuthVersion() {
        return authVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
