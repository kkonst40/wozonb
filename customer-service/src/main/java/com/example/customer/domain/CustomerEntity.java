package com.example.customer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customers")
public class CustomerEntity {

    @Id
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(nullable = false, unique = true, length = 320)
    private String email;

    @Column(length = 200)
    private String name;

    @Column(name = "password_hash", nullable = false, length = 60)
    private String passwordHash;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerEntity() {
    }

    public CustomerEntity(
            UUID customerId,
            String email,
            String name,
            String passwordHash,
            Instant createdAt
    ) {
        this.customerId = customerId;
        this.email = email;
        this.name = name;
        this.passwordHash = passwordHash;
        this.authVersion = 0L;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public void update(String email, String name, Instant updatedAt) {
        this.email = email;
        this.name = name;
        this.updatedAt = updatedAt;
    }

    public void changePassword(String passwordHash, Instant updatedAt) {
        this.passwordHash = passwordHash;
        this.authVersion = this.authVersion + 1;
        this.updatedAt = updatedAt;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getEmail() {
        return email;
    }

    public String getName() {
        return name;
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
