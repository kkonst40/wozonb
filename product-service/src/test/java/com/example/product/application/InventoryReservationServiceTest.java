package com.example.product.application;

import com.example.product.domain.ProductEntity;
import com.example.product.domain.ProductStockEntity;
import com.example.product.domain.ReservationStatus;
import com.example.product.domain.StockMovementEntity;
import com.example.product.domain.StockReservationEntity;
import com.example.product.domain.StockReservationItemEntity;
import com.example.product.repository.ProductRepository;
import com.example.product.repository.ProductStockRepository;
import com.example.product.repository.StockMovementRepository;
import com.example.product.repository.StockReservationItemRepository;
import com.example.product.repository.StockReservationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InventoryReservationServiceTest {

    private static final UUID SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final ProductStockRepository productStockRepository = mock(ProductStockRepository.class);
    private final StockReservationRepository stockReservationRepository =
            mock(StockReservationRepository.class);
    private final StockReservationItemRepository stockReservationItemRepository =
            mock(StockReservationItemRepository.class);
    private final StockMovementRepository stockMovementRepository =
            mock(StockMovementRepository.class);
    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final InventoryReservationService service = new InventoryReservationService(
            productRepository,
            productStockRepository,
            stockReservationRepository,
            stockReservationItemRepository,
            stockMovementRepository,
            meterRegistry,
            Duration.ofMinutes(30)
    );

    @Test
    void rejectsNonPositiveReservationTtl() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new InventoryReservationService(
                        productRepository,
                        productStockRepository,
                        stockReservationRepository,
                        stockReservationItemRepository,
                        stockMovementRepository,
                        meterRegistry,
                        Duration.ZERO
                )
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> new InventoryReservationService(
                        productRepository,
                        productStockRepository,
                        stockReservationRepository,
                        stockReservationItemRepository,
                        stockMovementRepository,
                        meterRegistry,
                        Duration.ofSeconds(-1)
                )
        );
    }

    @Test
    void validatesReservationCommand() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        List<ReserveStockCommand> invalidCommands = Arrays.asList(
                null,
                new ReserveStockCommand(null, List.of(
                        new ReserveStockCommand.ReserveStockItemCommand(productId, 1)
                )),
                new ReserveStockCommand(orderId, null),
                new ReserveStockCommand(orderId, List.of()),
                new ReserveStockCommand(orderId, Arrays.asList(
                        (ReserveStockCommand.ReserveStockItemCommand) null
                )),
                new ReserveStockCommand(orderId, List.of(
                        new ReserveStockCommand.ReserveStockItemCommand(null, 1)
                )),
                new ReserveStockCommand(orderId, List.of(
                        new ReserveStockCommand.ReserveStockItemCommand(productId, 0)
                )),
                new ReserveStockCommand(orderId, List.of(
                        new ReserveStockCommand.ReserveStockItemCommand(productId, -1)
                )),
                new ReserveStockCommand(orderId, List.of(
                        new ReserveStockCommand.ReserveStockItemCommand(
                                productId,
                                ProductService.MAX_QUANTITY + 1
                        )
                )),
                new ReserveStockCommand(orderId, List.of(
                        new ReserveStockCommand.ReserveStockItemCommand(
                                productId,
                                ProductService.MAX_QUANTITY
                        ),
                        new ReserveStockCommand.ReserveStockItemCommand(productId, 1)
                ))
        );

        for (ReserveStockCommand command : invalidCommands) {
            assertThrows(
                    InvalidStockOperationException.class,
                    () -> service.reserve(command)
            );
        }
        verifyNoInteractions(
                productRepository,
                productStockRepository,
                stockReservationRepository,
                stockReservationItemRepository,
                stockMovementRepository
        );
    }

    @Test
    void reserveAggregatesDuplicateProductIds() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        ProductEntity product = product(productId, true);
        ProductStockEntity stock = new ProductStockEntity(productId, 10, null, NOW);
        StockReservationEntity reservation = new StockReservationEntity(
                orderId,
                NOW.plusSeconds(1800),
                NOW
        );
        when(stockReservationRepository.insertIfAbsent(
                eq(orderId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(1);
        when(productRepository.findAllById(any())).thenReturn(List.of(product));
        when(productStockRepository.lockAllByProductIdIn(any())).thenReturn(List.of(stock));
        when(stockReservationRepository.findById(orderId)).thenReturn(Optional.of(reservation));

        ReservationResult result = service.reserve(new ReserveStockCommand(
                orderId,
                List.of(
                        new ReserveStockCommand.ReserveStockItemCommand(productId, 1),
                        new ReserveStockCommand.ReserveStockItemCommand(productId, 2)
                )
        ));

        assertEquals(orderId, result.orderId());
        assertEquals(ReservationStatus.ACTIVE, result.status());
        assertFalse(result.replayed());
        assertEquals(1, result.items().size());
        assertEquals(productId, result.items().getFirst().productId());
        assertEquals(3, result.items().getFirst().quantity());
        assertEquals(3, stock.getReservedQuantity());
        assertEquals(1L, stock.getStockVersion());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StockReservationItemEntity>> itemsCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(stockReservationItemRepository).saveAll(itemsCaptor.capture());
        assertEquals(1, itemsCaptor.getValue().size());
        assertEquals(3, itemsCaptor.getValue().getFirst().getQuantity());
        verify(productStockRepository).save(stock);
        verify(stockMovementRepository).save(any(StockMovementEntity.class));
    }

    @Test
    void reserveReplaysMatchingReservationAndRejectsChangedItems() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        StockReservationEntity reservation = new StockReservationEntity(
                orderId,
                NOW.plusSeconds(1800),
                NOW
        );
        StockReservationItemEntity item = new StockReservationItemEntity(
                UUID.randomUUID(),
                orderId,
                productId,
                2
        );
        when(stockReservationRepository.insertIfAbsent(
                any(UUID.class),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(0);
        when(stockReservationRepository.findById(orderId)).thenReturn(Optional.of(reservation));
        when(stockReservationItemRepository.findAllByOrderIdOrderByProductId(orderId))
                .thenReturn(List.of(item));

        ReservationResult replay = service.reserve(new ReserveStockCommand(
                orderId,
                List.of(new ReserveStockCommand.ReserveStockItemCommand(productId, 2))
        ));
        assertTrue(replay.replayed());
        assertEquals(ReservationStatus.ACTIVE, replay.status());
        assertEquals(1, replay.items().size());
        assertEquals(2, replay.items().getFirst().quantity());
        verifyNoInteractions(productRepository, productStockRepository, stockMovementRepository);

        ReservationConflictException conflict = assertThrows(
                ReservationConflictException.class,
                () -> service.reserve(new ReserveStockCommand(
                        orderId,
                        List.of(new ReserveStockCommand.ReserveStockItemCommand(productId, 3))
                ))
        );
        assertEquals(orderId, conflict.getOrderId());
        assertEquals(ReservationStatus.ACTIVE, conflict.getStatus());
        verifyNoInteractions(productRepository, productStockRepository, stockMovementRepository);
    }

    @Test
    void reserveRejectsUnknownAndInactiveProducts() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(stockReservationRepository.insertIfAbsent(
                any(UUID.class),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(1);
        when(productRepository.findAllById(any())).thenReturn(List.of());

        assertThrows(
                ProductNotFoundException.class,
                () -> service.reserve(new ReserveStockCommand(
                        orderId,
                        List.of(new ReserveStockCommand.ReserveStockItemCommand(productId, 1))
                ))
        );

        when(productRepository.findAllById(any())).thenReturn(List.of(product(productId, false)));
        ProductNotAvailableException notAvailable = assertThrows(
                ProductNotAvailableException.class,
                () -> service.reserve(new ReserveStockCommand(
                        orderId,
                        List.of(new ReserveStockCommand.ReserveStockItemCommand(productId, 1))
                ))
        );
        assertEquals(productId, notAvailable.getProductId());
        verifyNoInteractions(productStockRepository, stockMovementRepository);
    }

    @Test
    void confirmRejectsReleasedAndExpiredReservations() {
        UUID releasedOrderId = UUID.randomUUID();
        StockReservationEntity released = new StockReservationEntity(
                releasedOrderId,
                NOW.plusSeconds(1800),
                NOW
        );
        released.release(NOW);
        when(stockReservationRepository.findLockedById(releasedOrderId))
                .thenReturn(Optional.of(released));
        when(stockReservationItemRepository.findAllByOrderIdOrderByProductId(releasedOrderId))
                .thenReturn(List.of());

        ReservationConflictException releasedConflict = assertThrows(
                ReservationConflictException.class,
                () -> service.confirm(releasedOrderId)
        );
        assertEquals(ReservationStatus.RELEASED, releasedConflict.getStatus());

        UUID expiredOrderId = UUID.randomUUID();
        StockReservationEntity expired = new StockReservationEntity(
                expiredOrderId,
                NOW.plusSeconds(1800),
                NOW
        );
        expired.expire(NOW);
        when(stockReservationRepository.findLockedById(expiredOrderId))
                .thenReturn(Optional.of(expired));
        when(stockReservationItemRepository.findAllByOrderIdOrderByProductId(expiredOrderId))
                .thenReturn(List.of());

        ReservationConflictException expiredConflict = assertThrows(
                ReservationConflictException.class,
                () -> service.confirm(expiredOrderId)
        );
        assertEquals(ReservationStatus.EXPIRED, expiredConflict.getStatus());
        verifyNoInteractions(productStockRepository, stockMovementRepository);
    }

    @Test
    void confirmReturnsDuplicateForAlreadyConfirmedReservation() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        StockReservationEntity reservation = new StockReservationEntity(
                orderId,
                NOW.plusSeconds(1800),
                NOW
        );
        reservation.confirm(false, NOW);
        when(stockReservationRepository.findLockedById(orderId))
                .thenReturn(Optional.of(reservation));
        when(stockReservationItemRepository.findAllByOrderIdOrderByProductId(orderId))
                .thenReturn(List.of(new StockReservationItemEntity(
                        UUID.randomUUID(),
                        orderId,
                        productId,
                        2
                )));

        ReservationResult result = service.confirm(orderId);

        assertEquals(ReservationStatus.CONFIRMED, result.status());
        assertTrue(result.replayed());
        assertEquals(1, result.items().size());
        verifyNoInteractions(productStockRepository, stockMovementRepository);
    }

    @Test
    void releaseRejectsConfirmedAndRepeatsReleasedOrExpiredIdempotently() {
        UUID confirmedOrderId = UUID.randomUUID();
        StockReservationEntity confirmed = new StockReservationEntity(
                confirmedOrderId,
                NOW.plusSeconds(1800),
                NOW
        );
        confirmed.confirm(false, NOW);
        when(stockReservationRepository.findLockedById(confirmedOrderId))
                .thenReturn(Optional.of(confirmed));
        when(stockReservationItemRepository.findAllByOrderIdOrderByProductId(confirmedOrderId))
                .thenReturn(List.of());

        ReservationConflictException conflict = assertThrows(
                ReservationConflictException.class,
                () -> service.release(confirmedOrderId)
        );
        assertEquals(ReservationStatus.CONFIRMED, conflict.getStatus());

        for (ReservationStatus status : List.of(
                ReservationStatus.RELEASED,
                ReservationStatus.EXPIRED
        )) {
            UUID orderId = UUID.randomUUID();
            StockReservationEntity reservation = new StockReservationEntity(
                    orderId,
                    NOW.plusSeconds(1800),
                    NOW
            );
            if (status == ReservationStatus.RELEASED) {
                reservation.release(NOW);
            } else {
                reservation.expire(NOW);
            }
            when(stockReservationRepository.findLockedById(orderId))
                    .thenReturn(Optional.of(reservation));
            when(stockReservationItemRepository.findAllByOrderIdOrderByProductId(orderId))
                    .thenReturn(List.of());

            ReservationResult result = service.release(orderId);

            assertEquals(status, result.status());
            assertTrue(result.replayed());
        }
        verifyNoInteractions(productStockRepository, stockMovementRepository);
    }

    @Test
    void expireReturnsFalseBeforeExpiry() {
        UUID orderId = UUID.randomUUID();
        StockReservationEntity reservation = new StockReservationEntity(
                orderId,
                Instant.now().plusSeconds(600),
                Instant.now()
        );
        when(stockReservationRepository.findLockedById(orderId))
                .thenReturn(Optional.of(reservation));

        assertFalse(service.expire(orderId));
        assertEquals(ReservationStatus.ACTIVE, reservation.getStatus());
        verifyNoInteractions(productStockRepository, stockMovementRepository);
    }

    @Test
    void expireReleasesExpiredActiveReservation() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        StockReservationEntity reservation = new StockReservationEntity(
                orderId,
                Instant.now().minusSeconds(60),
                Instant.now().minusSeconds(1800)
        );
        StockReservationItemEntity item = new StockReservationItemEntity(
                UUID.randomUUID(),
                orderId,
                productId,
                2
        );
        ProductStockEntity stock = new ProductStockEntity(productId, 5, null, NOW);
        stock.reserve(2, NOW);
        when(stockReservationRepository.findLockedById(orderId))
                .thenReturn(Optional.of(reservation));
        when(stockReservationItemRepository.findAllByOrderIdOrderByProductId(orderId))
                .thenReturn(List.of(item));
        when(productStockRepository.lockAllByProductIdIn(any())).thenReturn(List.of(stock));

        assertTrue(service.expire(orderId));

        assertEquals(ReservationStatus.EXPIRED, reservation.getStatus());
        assertEquals(0, stock.getReservedQuantity());
        assertEquals(5, stock.getOnHandQuantity());
        assertEquals(2L, stock.getStockVersion());
        verify(productStockRepository).save(stock);
        verify(stockMovementRepository).save(any(StockMovementEntity.class));
    }

    private ProductEntity product(UUID productId, boolean active) {
        return new ProductEntity(
                productId,
                "SKU-" + productId.toString().substring(0, 8).toUpperCase(),
                SELLER_ID,
                "Product",
                null,
                new BigDecimal("10.00"),
                "USD",
                active,
                NOW
        );
    }
}
