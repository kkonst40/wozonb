package com.example.order.application;

import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class OrderTimeoutScheduler {

    private static final Logger logger = LoggerFactory.getLogger(OrderTimeoutScheduler.class);

    private final OrderRepository orderRepository;
    private final MeterRegistry meterRegistry;
    private final boolean enabled;
    private final Duration pendingAlertAfter;
    private final int batchSize;
    private final AtomicLong stalePendingCount = new AtomicLong();

    public OrderTimeoutScheduler(
            OrderRepository orderRepository,
            MeterRegistry meterRegistry,
            @Value("${app.order.pending-alert-enabled:true}") boolean enabled,
            @Value("${app.order.pending-alert-after:15m}") Duration pendingAlertAfter,
            @Value("${app.order.timeout-batch-size:100}") int batchSize
    ) {
        if (pendingAlertAfter.isNegative() || pendingAlertAfter.isZero() || batchSize < 1) {
            throw new IllegalArgumentException("Invalid pending-order alert configuration");
        }
        this.orderRepository = orderRepository;
        this.meterRegistry = meterRegistry;
        this.enabled = enabled;
        this.pendingAlertAfter = pendingAlertAfter;
        this.batchSize = batchSize;
        Gauge.builder("orders.pending.stale", stalePendingCount, AtomicLong::get)
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${app.order.pending-alert-poll-interval:1m}")
    public void alertStalePendingOrders() {
        if (!enabled) {
            stalePendingCount.set(0);
            return;
        }

        Instant cutoff = Instant.now().minus(pendingAlertAfter);
        List<UUID> orderIds = orderRepository.findPendingIdsCreatedBefore(cutoff, batchSize);
        stalePendingCount.set(orderIds.size());
        for (UUID orderId : orderIds) {
            meterRegistry.counter("orders.pending.stale.detected").increment();
            logger.warn("Order {} has remained PENDING beyond {}", orderId, pendingAlertAfter);
        }
    }
}
