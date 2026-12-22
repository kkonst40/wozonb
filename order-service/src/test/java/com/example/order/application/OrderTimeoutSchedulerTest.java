package com.example.order.application;

import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderTimeoutSchedulerTest {

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    @Test
    void rejectsZeroAlertDelay() {
        assertThrows(IllegalArgumentException.class, () -> new OrderTimeoutScheduler(
                orderRepository, meterRegistry, true, Duration.ZERO, 100));
    }

    @Test
    void rejectsNegativeAlertDelay() {
        assertThrows(IllegalArgumentException.class, () -> new OrderTimeoutScheduler(
                orderRepository, meterRegistry, true, Duration.ofMinutes(-1), 100));
    }

    @Test
    void rejectsNonPositiveBatchSize() {
        assertThrows(IllegalArgumentException.class, () -> new OrderTimeoutScheduler(
                orderRepository, meterRegistry, true, Duration.ofMinutes(15), 0));
    }

    @Test
    void doesNothingWhenDisabled() {
        OrderTimeoutScheduler scheduler = new OrderTimeoutScheduler(
                orderRepository, meterRegistry, false, Duration.ofMinutes(15), 100);

        scheduler.alertStalePendingOrders();

        verifyNoInteractions(orderRepository);
        assertEquals(0.0, gaugeValue());
    }

    @Test
    void reportsStaleOrdersUsingConfiguredCutoffAndBatchSize() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(orderRepository.findPendingIdsCreatedBefore(any(), eq(50)))
                .thenReturn(List.of(first, second));
        OrderTimeoutScheduler scheduler = new OrderTimeoutScheduler(
                orderRepository, meterRegistry, true, Duration.ofMinutes(15), 50);

        scheduler.alertStalePendingOrders();

        assertEquals(2.0, gaugeValue());
        assertEquals(2.0, meterRegistry.find("orders.pending.stale.detected").counter().count());

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(orderRepository).findPendingIdsCreatedBefore(cutoff.capture(), eq(50));
        Duration age = Duration.between(cutoff.getValue(), Instant.now());
        assertTrue(age.compareTo(Duration.ofMinutes(14)) >= 0, "cutoff should be about 15 minutes ago");
        assertTrue(age.compareTo(Duration.ofMinutes(16)) <= 0, "cutoff should be about 15 minutes ago");
    }

    @Test
    void resetsGaugeWhenNoStaleOrdersRemain() {
        UUID first = UUID.randomUUID();
        when(orderRepository.findPendingIdsCreatedBefore(any(), anyInt()))
                .thenReturn(List.of(first), List.of());
        OrderTimeoutScheduler scheduler = new OrderTimeoutScheduler(
                orderRepository, meterRegistry, true, Duration.ofMinutes(15), 100);

        scheduler.alertStalePendingOrders();
        assertEquals(1.0, gaugeValue());

        scheduler.alertStalePendingOrders();
        assertEquals(0.0, gaugeValue());
    }

    private double gaugeValue() {
        var gauge = meterRegistry.find("orders.pending.stale").gauge();
        assertNotNull(gauge, "pending stale gauge must be registered");
        return gauge.value();
    }
}
