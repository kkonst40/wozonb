package com.example.order.application;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderItemEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.repository.OrderRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class SellerOrderService {

    private final OrderRepository orderRepository;

    public SellerOrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional(readOnly = true)
    public SellerOrderPageResult listOrders(UUID sellerId, OrderStatus status, int page, int size) {
        Page<OrderEntity> orders = orderRepository.searchBySeller(
                sellerId,
                status,
                PageRequest.of(page, size)
        );
        List<SellerOrderSummaryResult> items = orders.getContent().stream()
                .map(order -> toSummaryResult(order, sellerId))
                .toList();
        return new SellerOrderPageResult(
                items,
                orders.getNumber(),
                orders.getSize(),
                orders.getTotalElements(),
                orders.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public SellerOrderDetailResult getOrder(UUID sellerId, UUID orderId) {
        OrderEntity order = orderRepository.findWithItemsById(orderId)
                .filter(candidate -> !sellerItems(candidate, sellerId).isEmpty())
                .orElseThrow(() -> new OrderNotFoundException(orderId));
        List<SellerOrderItemResult> items = sellerItems(order, sellerId).stream()
                .sorted(Comparator.comparingInt(item -> item.getId().getLineNumber()))
                .map(this::toItemResult)
                .toList();
        return new SellerOrderDetailResult(
                order.getId(),
                order.getStatus().name(),
                order.getCurrency(),
                order.getCreatedAt(),
                order.getCancellationReason(),
                items.size(),
                totalQuantity(items),
                totalAmount(items),
                items
        );
    }

    @Transactional(readOnly = true)
    public SellerRevenueResult getRevenue(UUID sellerId) {
        Map<String, RevenueAccumulator> byCurrency = new TreeMap<>();
        for (Object[] row : orderRepository.aggregateSellerRevenue(sellerId)) {
            String currency = String.valueOf(row[0]).trim();
            OrderStatus status = OrderStatus.valueOf(String.valueOf(row[1]));
            BigDecimal amount = row[2] == null ? BigDecimal.ZERO : (BigDecimal) row[2];
            long orders = ((Number) row[3]).longValue();
            RevenueAccumulator accumulator = byCurrency.computeIfAbsent(
                    currency,
                    ignored -> new RevenueAccumulator()
            );
            switch (status) {
                case CONFIRMED -> {
                    accumulator.confirmedRevenue = accumulator.confirmedRevenue.add(amount);
                    accumulator.confirmedOrders += orders;
                }
                case PENDING -> {
                    accumulator.pendingAmount = accumulator.pendingAmount.add(amount);
                    accumulator.pendingOrders += orders;
                }
                case CANCELLED -> accumulator.cancelledOrders += orders;
            }
        }
        List<SellerRevenueCurrencyResult> items = byCurrency.entrySet().stream()
                .map(entry -> new SellerRevenueCurrencyResult(
                        entry.getKey(),
                        money(entry.getValue().confirmedRevenue),
                        entry.getValue().confirmedOrders,
                        money(entry.getValue().pendingAmount),
                        entry.getValue().pendingOrders,
                        entry.getValue().cancelledOrders
                ))
                .toList();
        return new SellerRevenueResult(items);
    }

    private SellerOrderSummaryResult toSummaryResult(OrderEntity order, UUID sellerId) {
        List<OrderItemEntity> items = sellerItems(order, sellerId);
        return new SellerOrderSummaryResult(
                order.getId(),
                order.getStatus().name(),
                order.getCurrency(),
                order.getCreatedAt(),
                order.getCancellationReason(),
                items.size(),
                items.stream().mapToLong(OrderItemEntity::getQuantity).sum(),
                totalAmount(items.stream().map(this::toItemResult).toList())
        );
    }

    private List<OrderItemEntity> sellerItems(OrderEntity order, UUID sellerId) {
        return order.getItems().stream()
                .filter(item -> sellerId.equals(item.getSellerId()))
                .toList();
    }

    private SellerOrderItemResult toItemResult(OrderItemEntity item) {
        BigDecimal lineTotal = money(item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
        return new SellerOrderItemResult(
                item.getId().getLineNumber(),
                item.getProductId(),
                item.getProductName(),
                item.getQuantity(),
                item.getUnitPrice(),
                lineTotal
        );
    }

    private long totalQuantity(List<SellerOrderItemResult> items) {
        return items.stream().mapToLong(SellerOrderItemResult::quantity).sum();
    }

    private BigDecimal totalAmount(List<SellerOrderItemResult> items) {
        return money(items.stream()
                .map(SellerOrderItemResult::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static final class RevenueAccumulator {
        private BigDecimal confirmedRevenue = BigDecimal.ZERO;
        private long confirmedOrders;
        private BigDecimal pendingAmount = BigDecimal.ZERO;
        private long pendingOrders;
        private long cancelledOrders;
    }
}
