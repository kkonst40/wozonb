package com.example.customer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_refresh_sessions")
public class CustomerRefreshSessionEntity {

    @Id
    @Column(name = "token_id", nullable = false)
    private UUID tokenId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected CustomerRefreshSessionEntity() {
    }

    public CustomerRefreshSessionEntity(
            UUID tokenId,
            UUID sessionId,
            UUID customerId,
            long authVersion,
            Instant expiresAt,
            Instant createdAt
    ) {
        this.tokenId = tokenId;
        this.sessionId = sessionId;
        this.customerId = customerId;
        this.authVersion = authVersion;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
        this.revokedAt = null;
    }

    public void revoke(Instant revokedAt) {
        if (this.revokedAt == null) {
            this.revokedAt = revokedAt;
        }
    }

    public UUID getTokenId() {
        return tokenId;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public long getAuthVersion() {
        return authVersion;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}
