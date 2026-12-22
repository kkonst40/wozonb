package com.example.product.application;

import com.example.product.domain.ReservationStatus;
import com.example.product.repository.StockReservationRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StockExpirySchedulerTest {

    private final StockReservationRepository stockReservationRepository =
            mock(StockReservationRepository.class);
    private final InventoryReservationService inventoryReservationService =
            mock(InventoryReservationService.class);

    @Test
    void rejectsNonPositiveBatchSize() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new StockExpiryScheduler(
                        stockReservationRepository,
                        inventoryReservationService,
                        true,
                        0
                )
        );
    }

    @Test
    void doesNothingWhenDisabled() {
        StockExpiryScheduler scheduler = new StockExpiryScheduler(
                stockReservationRepository,
                inventoryReservationService,
                false,
                100
        );

        scheduler.expireReservations();

        verifyNoInteractions(stockReservationRepository, inventoryReservationService);
    }

    @Test
    void expiresBatchAndContinuesAfterFailure() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        when(stockReservationRepository.findExpiredActiveIds(
                eq(ReservationStatus.ACTIVE),
                any(Instant.class),
                any(Pageable.class)
        )).thenReturn(List.of(first, second, third));
        doThrow(new RuntimeException("expiry failed"))
                .when(inventoryReservationService).expire(first);
        StockExpiryScheduler scheduler = new StockExpiryScheduler(
                stockReservationRepository,
                inventoryReservationService,
                true,
                2
        );

        scheduler.expireReservations();

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(stockReservationRepository).findExpiredActiveIds(
                eq(ReservationStatus.ACTIVE),
                any(Instant.class),
                pageableCaptor.capture()
        );
        assertEquals(0, pageableCaptor.getValue().getPageNumber());
        assertEquals(2, pageableCaptor.getValue().getPageSize());
        verify(inventoryReservationService).expire(first);
        verify(inventoryReservationService).expire(second);
        verify(inventoryReservationService).expire(third);
    }
}
