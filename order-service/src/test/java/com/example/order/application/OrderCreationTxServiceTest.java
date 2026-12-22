package com.example.order.application;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.messaging.contract.OrderCreatedEvent;
import com.example.order.outbox.OutboxWriter;
import com.example.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class OrderCreationTxServiceTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID PAYMENT_METHOD_ID = UUID.randomUUID();
    private static final UUID COFFEE_ID = UUID.randomUUID();
    private static final UUID TEA_ID = UUID.randomUUID();
    private static final UUID COFFEE_SELLER_ID = UUID.randomUUID();
    private static final UUID TEA_SELLER_ID = UUID.randomUUID();

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final OrderCreationTxService service = new OrderCreationTxService(orderRepository, outboxWriter);

    @Test
    void rejectsResolvedItemCountThatDoesNotMatchTheCommand() {
        CreateOrderCommand command = command(2);
        List<ResolvedOrderItem> resolved = List.of(item(COFFEE_ID, "Coffee", 1, "21.25"));

        assertThrows(IllegalArgumentException.class, () -> service.create(
                UUID.randomUUID(), command, resolved, "key", "hash"
        ));
        verify(orderRepository, never()).save(any());
        verify(outboxWriter, never()).write(any());
    }

    @Test
    void rejectsZeroTotal() {
        CreateOrderCommand command = command(1);
        List<ResolvedOrderItem> resolved = List.of(item(COFFEE_ID, "Coffee", 1, "0.00"));

        assertThrows(IllegalArgumentException.class, () -> service.create(
                UUID.randomUUID(), command, resolved, "key", "hash"
        ));
        verify(orderRepository, never()).save(any());
    }

    @Test
    void rejectsNegativeTotal() {
        CreateOrderCommand command = command(1);
        List<ResolvedOrderItem> resolved = List.of(item(COFFEE_ID, "Coffee", 1, "-5.00"));

        assertThrows(IllegalArgumentException.class, () -> service.create(
                UUID.randomUUID(), command, resolved, "key", "hash"
        ));
        verify(orderRepository, never()).save(any());
    }

    @Test
    void computesTotalAndAssignsSequentialLineNumbers() {
        CreateOrderCommand command = command(2);
        List<ResolvedOrderItem> resolved = List.of(
                item(COFFEE_ID, "Coffee", 2, "21.25"),
                item(TEA_ID, "Tea", 1, "8.50")
        );

        OrderEntity order = service.create(UUID.randomUUID(), command, resolved, "key", "hash");

        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(new BigDecimal("51.00"), order.getTotalAmount());
        assertEquals(2, order.getItems().size());
        assertEquals(1, order.getItems().get(0).getId().getLineNumber());
        assertEquals(COFFEE_ID, order.getItems().get(0).getProductId());
        assertEquals(COFFEE_SELLER_ID, order.getItems().get(0).getSellerId());
        assertEquals(2, order.getItems().get(0).getQuantity());
        assertEquals(2, order.getItems().get(1).getId().getLineNumber());
        assertEquals(TEA_ID, order.getItems().get(1).getProductId());
        assertEquals(TEA_SELLER_ID, order.getItems().get(1).getSellerId());

        verify(orderRepository).save(order);
        ArgumentCaptor<OrderCreatedEvent> captor = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        verify(outboxWriter).write(captor.capture());
        OrderCreatedEvent event = captor.getValue();
        assertNotNull(event.eventId());
        assertEquals(OrderCreatedEvent.EVENT_TYPE, event.eventType());
        assertEquals(OrderCreatedEvent.AGGREGATE_TYPE, event.aggregateType());
        assertEquals(order.getId(), event.aggregateId());
        assertEquals(order.getId(), event.payload().id());
        assertEquals(CUSTOMER_ID, event.payload().customerId());
        assertEquals(PAYMENT_METHOD_ID, event.payload().paymentMethodId());
        assertEquals("PENDING", event.payload().status());
        assertEquals("USD", event.payload().currency());
        assertEquals(new BigDecimal("51.00"), event.payload().totalAmount());
        assertEquals(order.getCreatedAt(), event.payload().createdAt());
        assertEquals(2, event.payload().items().size());
        assertEquals(1, event.payload().items().get(0).lineNumber());
        assertEquals("Coffee", event.payload().items().get(0).productName());
        assertEquals(2, event.payload().items().get(1).lineNumber());
        assertEquals("Tea", event.payload().items().get(1).productName());
    }

    @Test
    void keepsDuplicateProductLinesInsteadOfMergingThem() {
        CreateOrderCommand command = command(2);
        List<ResolvedOrderItem> resolved = List.of(
                item(COFFEE_ID, "Coffee", 1, "21.25"),
                item(COFFEE_ID, "Coffee", 1, "21.25")
        );

        OrderEntity order = service.create(UUID.randomUUID(), command, resolved, "key", "hash");

        assertEquals(2, order.getItems().size());
        assertEquals(new BigDecimal("42.50"), order.getTotalAmount());
        ArgumentCaptor<OrderCreatedEvent> captor = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        verify(outboxWriter).write(captor.capture());
        assertEquals(2, captor.getValue().payload().items().size());
    }

    @Test
    void usesProvidedOrderIdAndGeneratesIndependentEventIds() {
        CreateOrderCommand command = command(1);
        List<ResolvedOrderItem> resolved = List.of(item(COFFEE_ID, "Coffee", 1, "21.25"));
        UUID firstOrderId = UUID.randomUUID();
        UUID secondOrderId = UUID.randomUUID();

        OrderEntity first = service.create(firstOrderId, command, resolved, "key-1", "hash");
        OrderEntity second = service.create(secondOrderId, command, resolved, "key-2", "hash");

        assertEquals(firstOrderId, first.getId());
        assertEquals(secondOrderId, second.getId());

        ArgumentCaptor<OrderCreatedEvent> captor = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        verify(outboxWriter, org.mockito.Mockito.times(2)).write(captor.capture());
        assertEquals(false, captor.getAllValues().get(0).eventId().equals(captor.getAllValues().get(1).eventId()));
    }

    private CreateOrderCommand command(int itemCount) {
        List<CreateOrderItemCommand> items = itemCount == 1
                ? List.of(new CreateOrderItemCommand(COFFEE_ID, 1))
                : List.of(
                        new CreateOrderItemCommand(COFFEE_ID, 1),
                        new CreateOrderItemCommand(TEA_ID, 1)
                );
        return new CreateOrderCommand(CUSTOMER_ID, PAYMENT_METHOD_ID, "USD", items);
    }

    private ResolvedOrderItem item(UUID productId, String name, int quantity, String price) {
        UUID sellerId = productId.equals(COFFEE_ID) ? COFFEE_SELLER_ID : TEA_SELLER_ID;
        return new ResolvedOrderItem(
                productId,
                name,
                quantity,
                new BigDecimal(price),
                sellerId
        );
    }
}
