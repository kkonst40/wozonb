package com.example.cart.application;

import com.example.cart.repository.CartRepository;
import com.example.cart.repository.CartRepository.CartItemRow;
import com.example.cart.repository.CartRepository.CartRow;
import com.example.cart.repository.CartRepository.CartSnapshot;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CartServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    private CartRepository repository;
    private SimpleMeterRegistry meterRegistry;
    private CartService service;

    @BeforeEach
    void setUp() {
        repository = mock(CartRepository.class);
        meterRegistry = new SimpleMeterRegistry();
        service = new CartService(repository, new CartMetrics(meterRegistry));
    }

    @Test
    void getCartReadsSingleSnapshotAndReturnsCanonicalEmptyWhenMissing() {
        UUID customerId = UUID.randomUUID();
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.empty());

        CartResult result = service.getCart(customerId);

        assertCanonicalEmpty(result, customerId);
        verify(repository).findCartWithItems(customerId);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getCartReturnsCanonicalEmptyWhenSnapshotHasNoItems() {
        UUID customerId = UUID.randomUUID();
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                new CartRow(customerId, "USD", NOW, NOW),
                List.of()
        )));

        CartResult result = service.getCart(customerId);

        assertCanonicalEmpty(result, customerId);
        verify(repository).findCartWithItems(customerId);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getCartMapsSnapshotWithItemsAndTotals() {
        UUID customerId = UUID.randomUUID();
        UUID firstProduct = UUID.randomUUID();
        UUID secondProduct = UUID.randomUUID();
        Instant firstAdded = Instant.parse("2026-01-01T10:00:00Z");
        Instant secondAdded = Instant.parse("2026-01-01T11:00:00Z");
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                new CartRow(customerId, "USD", NOW, NOW.plusSeconds(5)),
                List.of(
                        new CartItemRow(firstProduct, 2, firstAdded, firstAdded),
                        new CartItemRow(secondProduct, 3, secondAdded, NOW)
                )
        )));

        CartResult result = service.getCart(customerId);

        assertEquals(customerId, result.customerId());
        assertEquals("USD", result.currency());
        assertEquals(5, result.totalQuantity());
        assertEquals(NOW.plusSeconds(5), result.updatedAt());
        assertEquals(2, result.items().size());
        CartItemResult first = result.items().get(0);
        assertEquals(firstProduct, first.productId());
        assertEquals(2, first.quantity());
        assertEquals(firstAdded, first.addedAt());
        assertEquals(firstAdded, first.updatedAt());
        CartItemResult second = result.items().get(1);
        assertEquals(secondProduct, second.productId());
        assertEquals(3, second.quantity());
        assertEquals(secondAdded, second.addedAt());
        assertEquals(NOW, second.updatedAt());
    }

    @Test
    void getCartRejectsMissingCustomerId() {
        assertThrows(InvalidCartException.class, () -> service.getCart(null));
        verifyNoInteractions(repository);
    }

    @Test
    void addItemValidatesInput() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();

        assertThrows(InvalidCartException.class, () -> service.addItem(
                null, new AddCartItemCommand(productId, 1, "USD")));
        assertThrows(NullPointerException.class, () -> service.addItem(customerId, null));
        assertThrows(InvalidCartException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(null, 1, "USD")));
        assertThrows(InvalidCartException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 0, "USD")));
        assertThrows(InvalidCartException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 1000, "USD")));
        assertThrows(InvalidCartException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 1, null)));
        assertThrows(InvalidCartException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 1, "usd")));
        assertThrows(InvalidCartException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 1, "US")));

        verifyNoInteractions(repository);
        assertEquals(0, actionCount("add"));
    }

    @Test
    void addItemAccumulatesQuantityOnExistingLine() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CartRow cart = new CartRow(customerId, "USD", NOW, NOW);
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.of(cart));
        when(repository.findItem(customerId, productId))
                .thenReturn(Optional.of(new CartItemRow(productId, 2, NOW, NOW)));
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                cart,
                List.of(new CartItemRow(productId, 5, NOW, NOW))
        )));

        CartResult result = service.addItem(
                customerId, new AddCartItemCommand(productId, 3, "USD"));

        assertEquals(5, result.totalQuantity());
        verify(repository).insertCartIfAbsent(customerId, "USD");
        verify(repository).updateItemQuantity(customerId, productId, 5);
        verify(repository).touchCart(customerId);
        verify(repository, never()).insertItem(any(), any(), anyInt());
        assertEquals(1, actionCount("add"));
    }

    @Test
    void addItemCreatesNewLine() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CartRow cart = new CartRow(customerId, "USD", NOW, NOW);
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.of(cart));
        when(repository.findItem(customerId, productId)).thenReturn(Optional.empty());
        when(repository.countItems(customerId)).thenReturn(0);
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                cart,
                List.of(new CartItemRow(productId, 2, NOW, NOW))
        )));

        CartResult result = service.addItem(
                customerId, new AddCartItemCommand(productId, 2, "USD"));

        assertEquals(2, result.totalQuantity());
        verify(repository).insertItem(customerId, productId, 2);
        verify(repository).touchCart(customerId);
        verify(repository, never()).updateItemQuantity(any(), any(), anyInt());
        assertEquals(1, actionCount("add"));
    }

    @Test
    void addItemRejectsQuantityOverMaximum() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));
        when(repository.findItem(customerId, productId))
                .thenReturn(Optional.of(new CartItemRow(productId, 999, NOW, NOW)));

        assertThrows(CartQuantityExceededException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 1, "USD")));

        verify(repository, never()).updateItemQuantity(any(), any(), anyInt());
        verify(repository, never()).touchCart(customerId);
        assertEquals(0, actionCount("add"));
    }

    @Test
    void addItemRejectsNewLineWhenCartIsFull() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));
        when(repository.findItem(customerId, productId)).thenReturn(Optional.empty());
        when(repository.countItems(customerId)).thenReturn(CartService.MAX_ITEMS);

        assertThrows(CartItemLimitExceededException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 1, "USD")));

        verify(repository, never()).insertItem(any(), any(), anyInt());
        verify(repository, never()).touchCart(customerId);
        assertEquals(0, actionCount("add"));
    }

    @Test
    void addItemRejectsCurrencyConflict() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "EUR", NOW, NOW)));

        CartCurrencyConflictException exception = assertThrows(
                CartCurrencyConflictException.class,
                () -> service.addItem(
                        customerId, new AddCartItemCommand(productId, 1, "USD"))
        );

        assertTrue(exception.getMessage().contains("EUR"));
        assertTrue(exception.getMessage().contains("USD"));
        verify(repository, never()).findItem(any(), any());
        verify(repository, never()).touchCart(customerId);
        assertEquals(0, actionCount("add"));
    }

    @Test
    void addItemFailsWhenCartRowCannotBeLocked() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () -> service.addItem(
                customerId, new AddCartItemCommand(productId, 1, "USD")));

        verify(repository, times(3)).insertCartIfAbsent(customerId, "USD");
        verify(repository, times(3)).findCartForUpdate(customerId);
        verify(repository, never()).insertItem(any(), any(), anyInt());
        assertEquals(0, actionCount("add"));
    }

    @Test
    void setItemValidatesInput() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();

        assertThrows(InvalidCartException.class, () -> service.setItem(
                null, productId, new SetCartItemCommand(1, "USD")));
        assertThrows(InvalidCartException.class, () -> service.setItem(
                customerId, null, new SetCartItemCommand(1, "USD")));
        assertThrows(NullPointerException.class, () -> service.setItem(
                customerId, productId, null));
        assertThrows(InvalidCartException.class, () -> service.setItem(
                customerId, productId, new SetCartItemCommand(0, "USD")));
        assertThrows(InvalidCartException.class, () -> service.setItem(
                customerId, productId, new SetCartItemCommand(1000, "USD")));
        assertThrows(InvalidCartException.class, () -> service.setItem(
                customerId, productId, new SetCartItemCommand(1, "usd")));

        verifyNoInteractions(repository);
        assertEquals(0, actionCount("set"));
    }

    @Test
    void setItemWithUnchangedQuantityIsNoOp() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CartRow cart = new CartRow(customerId, "USD", NOW, NOW);
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.of(cart));
        when(repository.findItem(customerId, productId))
                .thenReturn(Optional.of(new CartItemRow(productId, 2, NOW, NOW)));
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                cart,
                List.of(new CartItemRow(productId, 2, NOW, NOW))
        )));

        CartResult result = service.setItem(
                customerId, productId, new SetCartItemCommand(2, "USD"));

        assertEquals(2, result.totalQuantity());
        verify(repository, never()).updateItemQuantity(any(), any(), anyInt());
        verify(repository, never()).touchCart(customerId);
        verify(repository, never()).insertItem(any(), any(), anyInt());
        assertEquals(0, actionCount("set"));
    }

    @Test
    void setItemUpdatesExistingLineAndTouchesCart() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CartRow cart = new CartRow(customerId, "USD", NOW, NOW);
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.of(cart));
        when(repository.findItem(customerId, productId))
                .thenReturn(Optional.of(new CartItemRow(productId, 2, NOW, NOW)));
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                cart,
                List.of(new CartItemRow(productId, 5, NOW, NOW))
        )));

        CartResult result = service.setItem(
                customerId, productId, new SetCartItemCommand(5, "USD"));

        assertEquals(5, result.totalQuantity());
        verify(repository).updateItemQuantity(customerId, productId, 5);
        verify(repository).touchCart(customerId);
        assertEquals(1, actionCount("set"));
    }

    @Test
    void setItemCreatesMissingLine() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CartRow cart = new CartRow(customerId, "USD", NOW, NOW);
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.of(cart));
        when(repository.findItem(customerId, productId)).thenReturn(Optional.empty());
        when(repository.countItems(customerId)).thenReturn(CartService.MAX_ITEMS - 1);
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                cart,
                List.of(new CartItemRow(productId, 4, NOW, NOW))
        )));

        CartResult result = service.setItem(
                customerId, productId, new SetCartItemCommand(4, "USD"));

        assertEquals(4, result.totalQuantity());
        verify(repository).insertItem(customerId, productId, 4);
        verify(repository).touchCart(customerId);
        verify(repository, never()).updateItemQuantity(any(), any(), anyInt());
        assertEquals(1, actionCount("set"));
    }

    @Test
    void setItemRejectsNewLineWhenCartIsFull() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));
        when(repository.findItem(customerId, productId)).thenReturn(Optional.empty());
        when(repository.countItems(customerId)).thenReturn(CartService.MAX_ITEMS);

        assertThrows(CartItemLimitExceededException.class, () -> service.setItem(
                customerId, productId, new SetCartItemCommand(1, "USD")));

        verify(repository, never()).insertItem(any(), any(), anyInt());
        verify(repository, never()).touchCart(customerId);
        assertEquals(0, actionCount("set"));
    }

    @Test
    void removeItemFromMissingCartReturnsCanonicalEmptyWithoutSideEffects() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.empty());

        CartResult result = service.removeItem(customerId, productId);

        assertCanonicalEmpty(result, customerId);
        verify(repository, never()).deleteItem(any(), any());
        verify(repository, never()).deleteCart(any());
        verify(repository, never()).touchCart(any());
        assertEquals(0, actionCount("remove"));
    }

    @Test
    void removeItemForMissingProductIsNoOp() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));
        when(repository.deleteItem(customerId, productId)).thenReturn(0);
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                new CartRow(customerId, "USD", NOW, NOW),
                List.of(new CartItemRow(UUID.randomUUID(), 1, NOW, NOW))
        )));

        CartResult result = service.removeItem(customerId, productId);

        assertEquals(1, result.items().size());
        verify(repository, never()).countItems(any());
        verify(repository, never()).deleteCart(any());
        verify(repository, never()).touchCart(any());
        assertEquals(0, actionCount("remove"));
    }

    @Test
    void removeLastItemDeletesCartRow() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));
        when(repository.deleteItem(customerId, productId)).thenReturn(1);
        when(repository.countItems(customerId)).thenReturn(0);
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.empty());

        CartResult result = service.removeItem(customerId, productId);

        assertCanonicalEmpty(result, customerId);
        verify(repository).deleteCart(customerId);
        verify(repository, never()).touchCart(customerId);
        assertEquals(1, actionCount("remove"));
    }

    @Test
    void removeItemLeavesOtherLinesAndTouchesCart() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID remainingProduct = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));
        when(repository.deleteItem(customerId, productId)).thenReturn(1);
        when(repository.countItems(customerId)).thenReturn(1);
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                new CartRow(customerId, "USD", NOW, NOW),
                List.of(new CartItemRow(remainingProduct, 3, NOW, NOW))
        )));

        CartResult result = service.removeItem(customerId, productId);

        assertEquals(1, result.items().size());
        assertEquals(remainingProduct, result.items().getFirst().productId());
        verify(repository).touchCart(customerId);
        verify(repository, never()).deleteCart(any());
        assertEquals(1, actionCount("remove"));
    }

    @Test
    void clearCartDeletesExistingCartAndCountsChange() {
        UUID customerId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));

        CartResult result = service.clearCart(customerId);

        assertCanonicalEmpty(result, customerId);
        verify(repository).deleteCart(customerId);
        verify(repository, never()).findCartWithItems(any());
        assertEquals(1, actionCount("clear"));
    }

    @Test
    void clearMissingCartIsNoOp() {
        UUID customerId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.empty());

        CartResult result = service.clearCart(customerId);

        assertCanonicalEmpty(result, customerId);
        verify(repository, never()).deleteCart(any());
        assertEquals(0, actionCount("clear"));
    }

    @Test
    void mergeValidatesInput() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        MergeCartCommand.MergeCartItemCommand item =
                new MergeCartCommand.MergeCartItemCommand(productId, 1);

        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                null, new MergeCartCommand("USD", List.of(item))));
        assertThrows(NullPointerException.class, () -> service.mergeCart(customerId, null));
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand("usd", List.of(item))));
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand("USD", null)));
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand("USD", List.of())));
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand(
                        "USD", Collections.nCopies(CartService.MAX_ITEMS + 1, item))));
        List<MergeCartCommand.MergeCartItemCommand> nullEntry = new ArrayList<>();
        nullEntry.add(null);
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand("USD", nullEntry)));
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand("USD", List.of(
                        new MergeCartCommand.MergeCartItemCommand(null, 1)))));
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand("USD", List.of(
                        new MergeCartCommand.MergeCartItemCommand(productId, 0)))));
        assertThrows(InvalidCartException.class, () -> service.mergeCart(
                customerId, new MergeCartCommand("USD", List.of(
                        new MergeCartCommand.MergeCartItemCommand(productId, 1000)))));

        verifyNoInteractions(repository);
        assertEquals(0, actionCount("merge"));
    }

    @Test
    void mergeKeepsMaximumPerProductAndCollapsesDuplicates() {
        UUID customerId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        CartRow cart = new CartRow(customerId, "USD", NOW, NOW);
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.of(cart));
        when(repository.findItems(customerId)).thenReturn(List.of(
                new CartItemRow(first, 2, NOW, NOW),
                new CartItemRow(second, 5, NOW, NOW)
        ));
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                cart,
                List.of(
                        new CartItemRow(first, 4, NOW, NOW),
                        new CartItemRow(second, 5, NOW, NOW),
                        new CartItemRow(third, 7, NOW, NOW)
                )
        )));

        CartResult result = service.mergeCart(customerId, new MergeCartCommand("USD", List.of(
                new MergeCartCommand.MergeCartItemCommand(first, 4),
                new MergeCartCommand.MergeCartItemCommand(first, 2),
                new MergeCartCommand.MergeCartItemCommand(second, 3),
                new MergeCartCommand.MergeCartItemCommand(third, 7)
        )));

        assertEquals(16, result.totalQuantity());
        verify(repository).updateItemQuantity(customerId, first, 4);
        verify(repository, never()).updateItemQuantity(eq(customerId), eq(second), anyInt());
        verify(repository).insertItem(customerId, third, 7);
        verify(repository).touchCart(customerId);
        assertEquals(1, actionCount("merge"));
    }

    @Test
    void mergeWithoutIncreaseIsNoOp() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        CartRow cart = new CartRow(customerId, "USD", NOW, NOW);
        when(repository.findCartForUpdate(customerId)).thenReturn(Optional.of(cart));
        when(repository.findItems(customerId)).thenReturn(List.of(
                new CartItemRow(productId, 5, NOW, NOW)
        ));
        when(repository.findCartWithItems(customerId)).thenReturn(Optional.of(new CartSnapshot(
                cart,
                List.of(new CartItemRow(productId, 5, NOW, NOW))
        )));

        CartResult result = service.mergeCart(customerId, new MergeCartCommand("USD", List.of(
                new MergeCartCommand.MergeCartItemCommand(productId, 5),
                new MergeCartCommand.MergeCartItemCommand(productId, 3)
        )));

        assertEquals(5, result.totalQuantity());
        verify(repository, never()).insertItem(any(), any(), anyInt());
        verify(repository, never()).updateItemQuantity(any(), any(), anyInt());
        verify(repository, never()).touchCart(customerId);
        assertEquals(0, actionCount("merge"));
    }

    @Test
    void mergeRejectsNewLinesExceedingItemLimit() {
        UUID customerId = UUID.randomUUID();
        UUID firstNew = UUID.randomUUID();
        UUID secondNew = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "USD", NOW, NOW)));
        List<CartItemRow> existing = new ArrayList<>();
        for (int i = 0; i < CartService.MAX_ITEMS - 1; i++) {
            existing.add(new CartItemRow(UUID.randomUUID(), 1, NOW, NOW));
        }
        when(repository.findItems(customerId)).thenReturn(existing);

        assertThrows(CartItemLimitExceededException.class, () -> service.mergeCart(
                customerId,
                new MergeCartCommand("USD", List.of(
                        new MergeCartCommand.MergeCartItemCommand(firstNew, 1),
                        new MergeCartCommand.MergeCartItemCommand(secondNew, 1)
                ))
        ));

        verify(repository, never()).insertItem(any(), any(), anyInt());
        verify(repository, never()).updateItemQuantity(any(), any(), anyInt());
        verify(repository, never()).touchCart(customerId);
        assertEquals(0, actionCount("merge"));
    }

    @Test
    void mergeRejectsCurrencyConflict() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        when(repository.findCartForUpdate(customerId))
                .thenReturn(Optional.of(new CartRow(customerId, "EUR", NOW, NOW)));

        assertThrows(CartCurrencyConflictException.class, () -> service.mergeCart(
                customerId,
                new MergeCartCommand("USD", List.of(
                        new MergeCartCommand.MergeCartItemCommand(productId, 1)))
        ));

        verify(repository, never()).findItems(any());
        verify(repository, never()).insertItem(any(), any(), anyInt());
        verify(repository, never()).touchCart(customerId);
        assertEquals(0, actionCount("merge"));
    }

    @Test
    void cleanupExpiredValidatesParameters() {
        assertThrows(IllegalArgumentException.class,
                () -> service.cleanupExpired(null, 10));
        assertThrows(IllegalArgumentException.class,
                () -> service.cleanupExpired(Duration.ZERO, 10));
        assertThrows(IllegalArgumentException.class,
                () -> service.cleanupExpired(Duration.ofDays(-1), 10));
        assertThrows(IllegalArgumentException.class,
                () -> service.cleanupExpired(Duration.ofDays(1), 0));
        assertThrows(IllegalArgumentException.class,
                () -> service.cleanupExpired(Duration.ofDays(1), 1001));

        verifyNoInteractions(repository);
        assertNull(meterRegistry.find("carts.expired").counter());
    }

    @Test
    void cleanupExpiredDeletesUsingCutoffAndRecordsMetric() {
        Duration ttl = Duration.ofDays(30);
        Instant before = Instant.now().minus(ttl);
        when(repository.deleteExpired(any(Instant.class), eq(50))).thenReturn(3);

        int deleted = service.cleanupExpired(ttl, 50);
        Instant after = Instant.now().minus(ttl);

        assertEquals(3, deleted);
        ArgumentCaptor<Instant> cutoffCaptor = ArgumentCaptor.forClass(Instant.class);
        verify(repository).deleteExpired(cutoffCaptor.capture(), eq(50));
        Instant cutoff = cutoffCaptor.getValue();
        assertFalse(cutoff.isBefore(before));
        assertFalse(cutoff.isAfter(after));
        Counter counter = meterRegistry.find("carts.expired").counter();
        assertEquals(3.0, counter.count());
    }

    @Test
    void cleanupExpiredDoesNotRecordMetricWhenNothingDeleted() {
        when(repository.deleteExpired(any(Instant.class), eq(200))).thenReturn(0);

        int deleted = service.cleanupExpired(Duration.ofDays(30), 200);

        assertEquals(0, deleted);
        assertNull(meterRegistry.find("carts.expired").counter());
    }

    private void assertCanonicalEmpty(CartResult result, UUID customerId) {
        assertEquals(customerId, result.customerId());
        assertNull(result.currency());
        assertTrue(result.items().isEmpty());
        assertEquals(0, result.totalQuantity());
        assertNull(result.updatedAt());
    }

    private double actionCount(String action) {
        Counter counter = meterRegistry.find("carts.items.changed")
                .tag("action", action)
                .counter();
        return counter == null ? 0.0 : counter.count();
    }
}
