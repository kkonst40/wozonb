package com.example.order.application;

import com.example.order.catalog.CatalogProduct;
import com.example.order.catalog.ProductCatalog;
import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.inventory.InsufficientStockException;
import com.example.order.inventory.InventoryItem;
import com.example.order.inventory.InventoryProductUnavailableException;
import com.example.order.inventory.InventoryReservationClient;
import com.example.order.inventory.InventoryReservationConflictException;
import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class OrderService {

    private static final Logger logger = LoggerFactory.getLogger(OrderService.class);
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 255;
    private static final int MAX_ITEM_QUANTITY = 1_000_000_000;

    private final OrderRepository orderRepository;
    private final OrderCreationTxService orderCreationTxService;
    private final OrderRequestHasher requestHasher;
    private final ProductCatalog productCatalog;
    private final InventoryReservationClient inventoryReservationClient;
    private final MeterRegistry meterRegistry;

    public OrderService(
            OrderRepository orderRepository,
            OrderCreationTxService orderCreationTxService,
            OrderRequestHasher requestHasher,
            ProductCatalog productCatalog,
            InventoryReservationClient inventoryReservationClient,
            MeterRegistry meterRegistry
    ) {
        this.orderRepository = orderRepository;
        this.orderCreationTxService = orderCreationTxService;
        this.requestHasher = requestHasher;
        this.productCatalog = productCatalog;
        this.inventoryReservationClient = inventoryReservationClient;
        this.meterRegistry = meterRegistry;
    }

    public OrderCreationResult createOrder(CreateOrderCommand command, String idempotencyKey) {
        String key = requireIdempotencyKey(idempotencyKey);
        String requestHash = requestHasher.hash(command);

        var existing = orderRepository.findByCustomerIdAndIdempotencyKey(command.customerId(), key);
        if (existing.isPresent()) {
            return replay(existing.get(), command, requestHash);
        }

        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            List<ResolvedOrderItem> resolvedItems = resolveItems(command);
            UUID orderId = UUID.randomUUID();
            reserveInventory(orderId, resolvedItems);
            try {
                OrderEntity order = orderCreationTxService.create(
                        orderId,
                        command,
                        resolvedItems,
                        key,
                        requestHash
                );
                meterRegistry.counter(
                        "orders.created",
                        "currency", command.currency()
                ).increment();
                return new OrderCreationResult(toResult(order), false);
            } catch (DataIntegrityViolationException exception) {
                releaseQuietly(orderId);
                var existingAfterRace = orderRepository.findByCustomerIdAndIdempotencyKey(
                        command.customerId(),
                        key
                );
                if (existingAfterRace.isPresent()) {
                    meterRegistry.counter("orders.idempotency.race_recovered").increment();
                    return replay(existingAfterRace.get(), command, requestHash);
                }
                throw exception;
            } catch (RuntimeException exception) {
                var existingAfterCommit = findAfterAmbiguousFailure(command, key);
                if (existingAfterCommit == null) {
                    throw exception;
                }
                if (existingAfterCommit.isEmpty()) {
                    releaseQuietly(orderId);
                    throw exception;
                }
                OrderEntity existingOrder = existingAfterCommit.get();
                if (existingOrder.getId().equals(orderId)) {
                    return replay(existingOrder, command, requestHash);
                }
                releaseQuietly(orderId);
                meterRegistry.counter("orders.idempotency.race_recovered").increment();
                return replay(existingOrder, command, requestHash);
            }
        } finally {
            sample.stop(Timer.builder("orders.creation.duration")
                    .tag("currency", command.currency())
                    .register(meterRegistry));
        }
    }

    @Transactional(readOnly = true)
    public OrderResult getOrder(UUID orderId) {
        return orderRepository.findWithItemsById(orderId)
                .map(this::toResult)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    @Transactional(readOnly = true)
    public OrderPageResult listOrders(UUID customerId, OrderStatus status, int page, int size) {
        Page<OrderEntity> orders = orderRepository.search(
                customerId,
                status,
                PageRequest.of(page, size)
        );
        List<OrderSummaryResult> items = orders.getContent().stream()
                .map(this::toSummaryResult)
                .toList();
        return new OrderPageResult(
                items,
                orders.getNumber(),
                orders.getSize(),
                orders.getTotalElements(),
                orders.getTotalPages()
        );
    }

    private void reserveInventory(UUID orderId, List<ResolvedOrderItem> resolvedItems) {
        try {
            inventoryReservationClient.reserve(orderId, toInventoryItems(resolvedItems));
        } catch (InsufficientStockException | InventoryReservationConflictException exception) {
            throw exception;
        } catch (InventoryProductUnavailableException exception) {
            throw new InvalidOrderException(exception.getMessage());
        } catch (RuntimeException exception) {
            releaseQuietly(orderId);
            throw exception;
        }
    }

    private List<InventoryItem> toInventoryItems(List<ResolvedOrderItem> resolvedItems) {
        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        for (ResolvedOrderItem item : resolvedItems) {
            long total = (long) quantities.getOrDefault(item.productId(), 0) + item.quantity();
            if (total > MAX_ITEM_QUANTITY) {
                throw new InvalidOrderException(
                        "Total quantity for product " + item.productId()
                                + " exceeds " + MAX_ITEM_QUANTITY
                );
            }
            quantities.put(item.productId(), (int) total);
        }
        return quantities.entrySet().stream()
                .map(entry -> new InventoryItem(entry.getKey(), entry.getValue()))
                .toList();
    }

    private Optional<OrderEntity> findAfterAmbiguousFailure(
            CreateOrderCommand command,
            String key
    ) {
        try {
            return orderRepository.findByCustomerIdAndIdempotencyKey(command.customerId(), key);
        } catch (RuntimeException lookupFailure) {
            logger.error(
                    "Could not determine whether order for customer {} and key {} was committed; "
                            + "leaving inventory reservation for TTL cleanup",
                    command.customerId(),
                    key,
                    lookupFailure
            );
            return null;
        }
    }

    private void releaseQuietly(UUID orderId) {
        try {
            inventoryReservationClient.release(orderId);
        } catch (RuntimeException exception) {
            meterRegistry.counter("orders.inventory.release_failures").increment();
            logger.warn(
                    "Could not release inventory reservation {}; TTL cleanup will retry",
                    orderId,
                    exception
            );
        }
    }

    private OrderCreationResult replay(OrderEntity order, CreateOrderCommand command, String requestHash) {
        if (!requestHasher.matches(order, command, requestHash)) {
            meterRegistry.counter("orders.idempotency.conflicts").increment();
            throw new IdempotencyConflictException();
        }
        meterRegistry.counter("orders.idempotency.replayed").increment();
        return new OrderCreationResult(toResult(order), true);
    }

    private List<ResolvedOrderItem> resolveItems(CreateOrderCommand command) {
        Set<UUID> productIds = command.items().stream()
                .map(CreateOrderItemCommand::productId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<UUID, CatalogProduct> products = productCatalog.findByIds(productIds).stream()
                .collect(Collectors.toMap(
                        CatalogProduct::id,
                        Function.identity(),
                        (left, right) -> left
                ));
        return command.items().stream()
                .map(item -> {
                    CatalogProduct product = products.get(item.productId());
                    if (product == null) {
                        throw new InvalidOrderException(
                                "Unknown product: " + item.productId()
                        );
                    }
                    if (!product.active()) {
                        throw new InvalidOrderException("Product is not active: " + item.productId());
                    }
                    if (!product.currency().equals(command.currency())) {
                        throw new InvalidOrderException(
                                "Product currency does not match order currency: " + item.productId()
                        );
                    }
                    if (product.sellerId() == null) {
                        throw new IllegalStateException(
                                "Product catalog returned no sellerId for " + item.productId()
                        );
                    }
                    if (product.name() == null || product.name().isBlank()
                            || product.unitPrice() == null || product.unitPrice().signum() <= 0
                            || product.unitPrice().scale() > 2) {
                        throw new IllegalStateException(
                                "Product catalog returned invalid data for " + item.productId()
                        );
                    }
                    return new ResolvedOrderItem(
                            item.productId(),
                            product.name(),
                            item.quantity(),
                            product.unitPrice(),
                            product.sellerId()
                    );
                })
                .toList();
    }

    private String requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidIdempotencyKeyException("Idempotency-Key header is required");
        }
        if (idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new InvalidIdempotencyKeyException(
                    "Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters"
            );
        }
        return idempotencyKey;
    }

    private OrderSummaryResult toSummaryResult(OrderEntity order) {
        return new OrderSummaryResult(
                order.getId(),
                order.getCustomerId(),
                order.getPaymentMethodId(),
                order.getStatus().name(),
                order.getCurrency(),
                order.getTotalAmount(),
                order.getCreatedAt(),
                order.getCancellationReason()
        );
    }

    private OrderResult toResult(OrderEntity order) {
        List<OrderItemResult> items = order.getItems().stream()
                .sorted(Comparator.comparingInt(item -> item.getId().getLineNumber()))
                .map(item -> new OrderItemResult(
                        item.getId().getLineNumber(),
                        item.getProductId(),
                        item.getProductName(),
                        item.getQuantity(),
                        item.getUnitPrice()
                ))
                .toList();
        return new OrderResult(
                order.getId(),
                order.getCustomerId(),
                order.getPaymentMethodId(),
                order.getStatus().name(),
                order.getCurrency(),
                order.getTotalAmount(),
                order.getCreatedAt(),
                order.getCancellationReason(),
                items
        );
    }
}
