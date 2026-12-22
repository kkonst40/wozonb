package com.example.cart.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CartCleanupSchedulerTest {

    private final CartService cartService = mock(CartService.class);

    @Test
    void rejectsInvalidConfiguration() {
        Duration ttl = Duration.ofDays(30);

        assertThrows(IllegalArgumentException.class,
                () -> new CartCleanupScheduler(cartService, null, true, 10));
        assertThrows(IllegalArgumentException.class,
                () -> new CartCleanupScheduler(cartService, Duration.ZERO, true, 10));
        assertThrows(IllegalArgumentException.class,
                () -> new CartCleanupScheduler(cartService, Duration.ofDays(-1), true, 10));
        assertThrows(IllegalArgumentException.class,
                () -> new CartCleanupScheduler(cartService, ttl, true, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new CartCleanupScheduler(cartService, ttl, true, 1001));

        verifyNoInteractions(cartService);
    }

    @Test
    void doesNothingWhenDisabled() {
        CartCleanupScheduler scheduler =
                new CartCleanupScheduler(cartService, Duration.ofDays(30), false, 10);

        scheduler.cleanupExpiredCarts();

        verifyNoInteractions(cartService);
    }

    @Test
    void processesBatchesUntilPartialResult() {
        Duration ttl = Duration.ofDays(30);
        when(cartService.cleanupExpired(ttl, 2)).thenReturn(2, 2, 1);
        CartCleanupScheduler scheduler =
                new CartCleanupScheduler(cartService, ttl, true, 2);

        scheduler.cleanupExpiredCarts();

        verify(cartService, times(3)).cleanupExpired(ttl, 2);
    }

    @Test
    void stopsWhenBatchIsNotFull() {
        Duration ttl = Duration.ofDays(1);
        when(cartService.cleanupExpired(ttl, 200)).thenReturn(0);
        CartCleanupScheduler scheduler =
                new CartCleanupScheduler(cartService, ttl, true, 200);

        scheduler.cleanupExpiredCarts();

        verify(cartService, times(1)).cleanupExpired(ttl, 200);
    }

    @Test
    void swallowsCleanupFailures() {
        Duration ttl = Duration.ofDays(30);
        when(cartService.cleanupExpired(ttl, 10))
                .thenThrow(new IllegalStateException("database unavailable"));
        CartCleanupScheduler scheduler =
                new CartCleanupScheduler(cartService, ttl, true, 10);

        assertDoesNotThrow(scheduler::cleanupExpiredCarts);

        verify(cartService, times(1)).cleanupExpired(ttl, 10);
    }
}
