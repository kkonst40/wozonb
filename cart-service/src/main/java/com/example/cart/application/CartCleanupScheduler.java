package com.example.cart.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class CartCleanupScheduler {

    private static final Logger logger = LoggerFactory.getLogger(CartCleanupScheduler.class);

    private final CartService cartService;
    private final Duration ttl;
    private final boolean enabled;
    private final int batchSize;

    public CartCleanupScheduler(
            CartService cartService,
            @Value("${app.cart.ttl:30d}") Duration ttl,
            @Value("${app.cart.cleanup-enabled:true}") boolean enabled,
            @Value("${app.cart.cleanup-batch-size:200}") int batchSize
    ) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Cart TTL must be positive");
        }
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException("Cart cleanup batch size must be between 1 and 1000");
        }
        this.cartService = cartService;
        this.ttl = ttl;
        this.enabled = enabled;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.cart.cleanup-interval:1h}")
    public void cleanupExpiredCarts() {
        if (!enabled) {
            return;
        }
        try {
            int total = 0;
            int deleted;
            do {
                deleted = cartService.cleanupExpired(ttl, batchSize);
                total += deleted;
            } while (deleted == batchSize);
            if (total > 0) {
                logger.info("Removed {} expired carts", total);
            }
        } catch (RuntimeException exception) {
            logger.warn("Could not clean up expired carts", exception);
        }
    }
}
