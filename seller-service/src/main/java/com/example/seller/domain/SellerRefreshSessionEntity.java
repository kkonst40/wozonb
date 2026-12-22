package com.example.seller.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "seller_refresh_sessions")
public class SellerRefreshSessionEntity {

    @Id
    @Column(name = "token_id", nullable = false)
    private UUID tokenId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "seller_id", nullable = false)
    private UUID sellerId;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected SellerRefreshSessionEntity() {
    }

    public SellerRefreshSessionEntity(
            UUID tokenId,
            UUID sessionId,
            UUID sellerId,
            long authVersion,
            Instant expiresAt,
            Instant createdAt
    ) {
        this.tokenId = tokenId;
        this.sessionId = sessionId;
        this.sellerId = sellerId;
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

    public UUID getSellerId() {
        return sellerId;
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
