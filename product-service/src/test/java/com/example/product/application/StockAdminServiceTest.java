package com.example.product.application;

import com.example.product.domain.ProductStockEntity;
import com.example.product.domain.StockAdjustmentEntity;
import com.example.product.domain.StockAdjustmentType;
import com.example.product.domain.StockMovementEntity;
import com.example.product.repository.ProductRepository;
import com.example.product.repository.ProductStockRepository;
import com.example.product.repository.StockAdjustmentRepository;
import com.example.product.repository.StockMovementRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StockAdminServiceTest {

    private static final UUID PRODUCT_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final ProductStockRepository productStockRepository = mock(ProductStockRepository.class);
    private final StockMovementRepository stockMovementRepository = mock(StockMovementRepository.class);
    private final StockAdjustmentRepository stockAdjustmentRepository =
            mock(StockAdjustmentRepository.class);
    private final StockAdminService service = new StockAdminService(
            productRepository,
            productStockRepository,
            stockMovementRepository,
            stockAdjustmentRepository
    );

    @Test
    void returnsStockAndRejectsUnknownProductOrMissingStockRow() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(false);
        assertThrows(ProductNotFoundException.class, () -> service.get(PRODUCT_ID));

        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        when(productStockRepository.findById(PRODUCT_ID)).thenReturn(Optional.empty());
        assertThrows(StockNotInitializedException.class, () -> service.get(PRODUCT_ID));

        ProductStockEntity stock = stock(10, 9);
        stock.reserve(2, NOW);
        when(productStockRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(stock));

        StockResult result = service.get(PRODUCT_ID);

        assertEquals(PRODUCT_ID, result.productId());
        assertEquals(10, result.onHand());
        assertEquals(2, result.reserved());
        assertEquals(8, result.available());
        assertEquals(9, result.lowStockThreshold());
        assertTrue(result.lowStock());
        assertEquals(1L, result.stockVersion());
    }

    @Test
    void setUpdatesQuantityAndRecordsMovement() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        ProductStockEntity stock = stock(10, null);
        when(productStockRepository.lockByProductId(PRODUCT_ID))
                .thenReturn(Optional.of(stock));

        StockResult result = service.set(
                PRODUCT_ID,
                new SetStockCommand(4, "Stocktake", 0)
        );

        assertEquals(4, result.onHand());
        assertEquals(4, result.available());
        assertEquals(1L, result.stockVersion());
        assertEquals(4, stock.getOnHandQuantity());
        assertEquals(1L, stock.getStockVersion());
        verify(productStockRepository).save(stock);
        verify(stockMovementRepository).save(any(StockMovementEntity.class));
    }

    @Test
    void setWithUnchangedQuantityDoesNotBumpVersionOrRecordMovement() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        ProductStockEntity stock = stock(10, null);
        when(productStockRepository.lockByProductId(PRODUCT_ID))
                .thenReturn(Optional.of(stock));

        StockResult result = service.set(
                PRODUCT_ID,
                new SetStockCommand(10, "Stocktake", 0)
        );

        assertEquals(10, result.onHand());
        assertEquals(0L, result.stockVersion());
        assertEquals(0L, stock.getStockVersion());
        verify(productStockRepository, never()).save(any());
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void setRejectsStaleVersionAndQuantityBelowReserved() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        ProductStockEntity stock = stock(5, null);
        stock.reserve(4, NOW);
        when(productStockRepository.lockByProductId(PRODUCT_ID))
                .thenReturn(Optional.of(stock));

        StockVersionConflictException versionConflict = assertThrows(
                StockVersionConflictException.class,
                () -> service.set(PRODUCT_ID, new SetStockCommand(5, "Stocktake", 0))
        );
        assertEquals(1L, versionConflict.getCurrentStockVersion());

        StockBelowReservedException belowReserved = assertThrows(
                StockBelowReservedException.class,
                () -> service.set(PRODUCT_ID, new SetStockCommand(3, "Stocktake", 1))
        );
        assertEquals(3, belowReserved.getRequestedOnHand());
        assertEquals(4, belowReserved.getReserved());
        verify(productStockRepository, never()).save(any());
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void setRejectsInvalidQuantityReasonAndVersion() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);

        assertThrows(
                InvalidStockOperationException.class,
                () -> service.set(PRODUCT_ID, new SetStockCommand(-1, "Stocktake", 0))
        );
        assertThrows(
                InvalidStockOperationException.class,
                () -> service.set(
                        PRODUCT_ID,
                        new SetStockCommand(ProductService.MAX_QUANTITY + 1, "Stocktake", 0)
                )
        );
        assertThrows(
                InvalidStockOperationException.class,
                () -> service.set(PRODUCT_ID, new SetStockCommand(1, " ", 0))
        );
        assertThrows(
                InvalidStockOperationException.class,
                () -> service.set(PRODUCT_ID, new SetStockCommand(1, "x".repeat(501), 0))
        );
        assertThrows(
                InvalidStockOperationException.class,
                () -> service.set(PRODUCT_ID, new SetStockCommand(1, "Stocktake", -1))
        );
        verifyNoInteractions(productStockRepository, stockMovementRepository);
    }

    @Test
    void adjustValidatesIdempotencyKeyAndCommand() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        AdjustStockCommand valid = new AdjustStockCommand(1, StockAdjustmentType.RESTOCK, "Delivery");

        assertThrows(
                InvalidIdempotencyKeyException.class,
                () -> service.adjust(PRODUCT_ID, null, valid)
        );
        assertThrows(
                InvalidIdempotencyKeyException.class,
                () -> service.adjust(PRODUCT_ID, " ", valid)
        );
        assertThrows(
                InvalidIdempotencyKeyException.class,
                () -> service.adjust(PRODUCT_ID, "k".repeat(256), valid)
        );

        List<AdjustStockCommand> invalidCommands = List.of(
                new AdjustStockCommand(0, StockAdjustmentType.CORRECTION, "No change"),
                new AdjustStockCommand(1, null, "Missing type"),
                new AdjustStockCommand(1, StockAdjustmentType.DAMAGE, "Damage increase"),
                new AdjustStockCommand(-1, StockAdjustmentType.RESTOCK, "Negative restock"),
                new AdjustStockCommand(-1, StockAdjustmentType.RETURN, "Negative return"),
                new AdjustStockCommand(1, StockAdjustmentType.RESTOCK, " "),
                new AdjustStockCommand(1, StockAdjustmentType.RESTOCK, "x".repeat(501)),
                new AdjustStockCommand(
                        ProductService.MAX_QUANTITY + 1,
                        StockAdjustmentType.RESTOCK,
                        "Too much"
                )
        );
        for (AdjustStockCommand command : invalidCommands) {
            assertThrows(
                    InvalidStockOperationException.class,
                    () -> service.adjust(PRODUCT_ID, "key-1", command)
            );
        }
        verifyNoInteractions(stockAdjustmentRepository, productStockRepository, stockMovementRepository);
    }

    @Test
    void adjustPersistsStockMovementAndStoresResult() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        ProductStockEntity stock = stock(10, null);
        when(productStockRepository.lockByProductId(PRODUCT_ID))
                .thenReturn(Optional.of(stock));
        when(stockAdjustmentRepository.insertIfAbsent(
                eq("adjust-1"),
                eq(PRODUCT_ID),
                anyString(),
                eq(5),
                eq("RESTOCK"),
                eq("Delivery"),
                any(Instant.class)
        )).thenReturn(1);
        StockAdjustmentEntity adjustment = new StockAdjustmentEntity(
                "adjust-1",
                PRODUCT_ID,
                "hash",
                5,
                StockAdjustmentType.RESTOCK,
                "Delivery",
                NOW
        );
        when(stockAdjustmentRepository.findById("adjust-1"))
                .thenReturn(Optional.of(adjustment));

        StockResult result = service.adjust(
                PRODUCT_ID,
                "adjust-1",
                new AdjustStockCommand(5, StockAdjustmentType.RESTOCK, "Delivery")
        );

        assertEquals(15, result.onHand());
        assertEquals(0, result.reserved());
        assertEquals(15, result.available());
        assertEquals(1L, result.stockVersion());
        assertEquals(15, stock.getOnHandQuantity());
        verify(productStockRepository).save(stock);
        verify(stockMovementRepository).save(any(StockMovementEntity.class));
        verify(stockAdjustmentRepository).save(adjustment);
        assertEquals(15, adjustment.getResultOnHand());
        assertEquals(0, adjustment.getResultReserved());
        assertNull(adjustment.getResultLowStockThreshold());
        assertEquals(1L, adjustment.getResultStockVersion());
    }

    @Test
    void adjustReplaysStoredResultAndRejectsConflictingOrIncompleteReplays() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        AtomicReference<String> capturedHash = new AtomicReference<>();
        when(stockAdjustmentRepository.insertIfAbsent(
                anyString(),
                eq(PRODUCT_ID),
                anyString(),
                anyInt(),
                anyString(),
                anyString(),
                any(Instant.class)
        )).thenAnswer(invocation -> {
            capturedHash.set(invocation.getArgument(2));
            return 0;
        });
        AdjustStockCommand command = new AdjustStockCommand(
                5,
                StockAdjustmentType.RESTOCK,
                "Delivery"
        );

        when(stockAdjustmentRepository.findById("replay-key")).thenAnswer(invocation -> {
            StockAdjustmentEntity recorded = adjustmentWithHash(
                    "replay-key",
                    capturedHash.get()
            );
            recorded.recordResult(15, 2, 10, 4);
            return Optional.of(recorded);
        });

        StockResult replayed = service.adjust(PRODUCT_ID, "replay-key", command);

        assertEquals(15, replayed.onHand());
        assertEquals(2, replayed.reserved());
        assertEquals(13, replayed.available());
        assertEquals(10, replayed.lowStockThreshold());
        assertFalse(replayed.lowStock());
        assertEquals(4L, replayed.stockVersion());
        assertEquals(NOW, replayed.updatedAt());
        verifyNoInteractions(productStockRepository, stockMovementRepository);
        verify(stockAdjustmentRepository, never()).save(any());

        StockAdjustmentEntity conflict = adjustmentWithHash("conflict-key", "different-hash");
        when(stockAdjustmentRepository.findById("conflict-key"))
                .thenReturn(Optional.of(conflict));
        assertThrows(
                StockIdempotencyConflictException.class,
                () -> service.adjust(PRODUCT_ID, "conflict-key", command)
        );

        when(stockAdjustmentRepository.findById("incomplete-key")).thenAnswer(invocation ->
                Optional.of(adjustmentWithHash("incomplete-key", capturedHash.get()))
        );
        assertThrows(
                StockInconsistencyException.class,
                () -> service.adjust(PRODUCT_ID, "incomplete-key", command)
        );
    }

    @Test
    void adjustRejectsOutOfRangeResultAndResultBelowReserved() {
        when(productRepository.existsById(PRODUCT_ID)).thenReturn(true);
        ProductStockEntity stock = stock(5, null);
        stock.reserve(2, NOW);
        when(productStockRepository.lockByProductId(PRODUCT_ID))
                .thenReturn(Optional.of(stock));
        when(stockAdjustmentRepository.insertIfAbsent(
                anyString(),
                eq(PRODUCT_ID),
                anyString(),
                anyInt(),
                anyString(),
                anyString(),
                any(Instant.class)
        )).thenReturn(1);

        assertThrows(
                InvalidStockOperationException.class,
                () -> service.adjust(
                        PRODUCT_ID,
                        "negative",
                        new AdjustStockCommand(-6, StockAdjustmentType.CORRECTION, "Fix")
                )
        );
        assertThrows(
                InvalidStockOperationException.class,
                () -> service.adjust(
                        PRODUCT_ID,
                        "too-large",
                        new AdjustStockCommand(
                                ProductService.MAX_QUANTITY,
                                StockAdjustmentType.RESTOCK,
                                "Restock"
                        )
                )
        );
        StockBelowReservedException belowReserved = assertThrows(
                StockBelowReservedException.class,
                () -> service.adjust(
                        PRODUCT_ID,
                        "below-reserved",
                        new AdjustStockCommand(-4, StockAdjustmentType.DAMAGE, "Damage")
                )
        );
        assertEquals(1, belowReserved.getRequestedOnHand());
        assertEquals(2, belowReserved.getReserved());
        verify(productStockRepository, never()).save(any());
        verifyNoInteractions(stockMovementRepository);
    }

    private ProductStockEntity stock(int onHand, Integer lowStockThreshold) {
        return new ProductStockEntity(PRODUCT_ID, onHand, lowStockThreshold, NOW);
    }

    private StockAdjustmentEntity adjustmentWithHash(String key, String requestHash) {
        return new StockAdjustmentEntity(
                key,
                PRODUCT_ID,
                requestHash,
                5,
                StockAdjustmentType.RESTOCK,
                "Delivery",
                NOW
        );
    }
}
