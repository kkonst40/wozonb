package com.example.product.application;

import com.example.product.domain.ReservationStatus;
import com.example.product.repository.InventoryConflictRepository;
import com.example.product.repository.StockReservationRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class InventoryMetrics {

    public InventoryMetrics(
            MeterRegistry meterRegistry,
            StockReservationRepository stockReservationRepository,
            InventoryConflictRepository inventoryConflictRepository
    ) {
        Gauge.builder(
                        "products.stock.reservations.active",
                        stockReservationRepository,
                        repository -> repository.countByStatus(ReservationStatus.ACTIVE)
                )
                .register(meterRegistry);
        Gauge.builder(
                        "products.inventory.conflicts.open",
                        inventoryConflictRepository,
                        InventoryConflictRepository::countByResolvedAtIsNull
                )
                .register(meterRegistry);
    }
}
