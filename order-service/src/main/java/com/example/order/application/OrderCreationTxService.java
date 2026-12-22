package com.example.order.application;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderItemEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.messaging.contract.OrderCreatedEvent;
import com.example.order.outbox.OutboxWriter;
import com.example.order.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class OrderCreationTxService {

    private final OrderRepository orderRepository;
    private final OutboxWriter outboxWriter;

    public OrderCreationTxService(OrderRepository orderRepository, OutboxWriter outboxWriter) {
        this.orderRepository = orderRepository;
        this.outboxWriter = outboxWriter;
    }

    @Transactional
    public OrderEntity create(
            UUID orderId,
            CreateOrderCommand command,
            List<ResolvedOrderItem> resolvedItems,
            String idempotencyKey,
            String requestHash
    ) {
        if (resolvedItems.size() != command.items().size()) {
            throw new IllegalArgumentException("Resolved product list does not match order items");
        }
        Instant createdAt = Instant.now();
        BigDecimal totalAmount = resolvedItems.stream()
                .map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalAmount.signum() <= 0) {
            throw new IllegalArgumentException("Order total must be positive");
        }

        OrderEntity order = new OrderEntity(
                orderId,
                command.customerId(),
                command.paymentMethodId(),
                OrderStatus.PENDING,
                command.currency(),
                totalAmount,
                createdAt,
                idempotencyKey,
                requestHash,
                OrderRequestHasher.VERSION
        );

        List<OrderCreatedEvent.Item> eventItems = new ArrayList<>();
        for (int index = 0; index < resolvedItems.size(); index++) {
            ResolvedOrderItem item = resolvedItems.get(index);
            int lineNumber = index + 1;
            order.addItem(new OrderItemEntity(
                    orderId,
                    lineNumber,
                    item.sellerId(),
                    item.productId(),
                    item.productName(),
                    item.quantity(),
                    item.unitPrice()
            ));
            eventItems.add(new OrderCreatedEvent.Item(
                    lineNumber,
                    item.productId(),
                    item.productName(),
                    item.quantity(),
                    item.unitPrice()
            ));
        }

        orderRepository.save(order);
        outboxWriter.write(new OrderCreatedEvent(
                UUID.randomUUID(),
                OrderCreatedEvent.EVENT_TYPE,
                OrderCreatedEvent.AGGREGATE_TYPE,
                orderId,
                createdAt,
                new OrderCreatedEvent.Payload(
                        orderId,
                        command.customerId(),
                        command.paymentMethodId(),
                        OrderStatus.PENDING.name(),
                        command.currency(),
                        totalAmount,
                        createdAt,
                        eventItems
                )
        ));
        return order;
    }
}
