package com.example.product.application;

import com.example.product.domain.ReservationStatus;
import com.example.product.repository.StockReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class StockExpiryScheduler {

    private static final Logger logger = LoggerFactory.getLogger(StockExpiryScheduler.class);

    private final StockReservationRepository stockReservationRepository;
    private final InventoryReservationService inventoryReservationService;
    private final boolean enabled;
    private final int batchSize;

    public StockExpiryScheduler(
            StockReservationRepository stockReservationRepository,
            InventoryReservationService inventoryReservationService,
            @Value("${app.inventory.expiry-enabled:true}") boolean enabled,
            @Value("${app.inventory.expiry-batch-size:100}") int batchSize
    ) {
        if (batchSize < 1) {
            throw new IllegalArgumentException("Expiry batch size must be positive");
        }
        this.stockReservationRepository = stockReservationRepository;
        this.inventoryReservationService = inventoryReservationService;
        this.enabled = enabled;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.inventory.expiry-sweep-interval:30s}")
    public void expireReservations() {
        if (!enabled) {
            return;
        }
        List<UUID> orderIds = stockReservationRepository.findExpiredActiveIds(
                ReservationStatus.ACTIVE,
                Instant.now(),
                PageRequest.of(0, batchSize)
        );
        for (UUID orderId : orderIds) {
            try {
                inventoryReservationService.expire(orderId);
            } catch (RuntimeException exception) {
                logger.warn("Could not expire stock reservation {}", orderId, exception);
            }
        }
    }
}
