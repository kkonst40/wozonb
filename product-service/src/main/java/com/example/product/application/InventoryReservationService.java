package com.example.product.application;

import com.example.product.domain.ProductEntity;
import com.example.product.domain.ProductStockEntity;
import com.example.product.domain.ReservationStatus;
import com.example.product.domain.StockMovementEntity;
import com.example.product.domain.StockMovementType;
import com.example.product.domain.StockReservationEntity;
import com.example.product.domain.StockReservationItemEntity;
import com.example.product.repository.ProductRepository;
import com.example.product.repository.ProductStockRepository;
import com.example.product.repository.StockMovementRepository;
import com.example.product.repository.StockReservationItemRepository;
import com.example.product.repository.StockReservationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reservation commands use REQUIRES_NEW so the payment-result consumer can catch a
 * state conflict (for example an expired reservation) and retry late confirmation in
 * a fresh transaction without inheriting a rollback-only transaction.
 */
@Service
public class InventoryReservationService {

    private final ProductRepository productRepository;
    private final ProductStockRepository productStockRepository;
    private final StockReservationRepository stockReservationRepository;
    private final StockReservationItemRepository stockReservationItemRepository;
    private final StockMovementRepository stockMovementRepository;
    private final MeterRegistry meterRegistry;
    private final Duration reservationTtl;

    public InventoryReservationService(
            ProductRepository productRepository,
            ProductStockRepository productStockRepository,
            StockReservationRepository stockReservationRepository,
            StockReservationItemRepository stockReservationItemRepository,
            StockMovementRepository stockMovementRepository,
            MeterRegistry meterRegistry,
            @Value("${app.inventory.reservation-ttl:30m}") Duration reservationTtl
    ) {
        if (reservationTtl.isNegative() || reservationTtl.isZero()) {
            throw new IllegalArgumentException("Reservation TTL must be positive");
        }
        this.productRepository = productRepository;
        this.productStockRepository = productStockRepository;
        this.stockReservationRepository = stockReservationRepository;
        this.stockReservationItemRepository = stockReservationItemRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.meterRegistry = meterRegistry;
        this.reservationTtl = reservationTtl;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReservationResult reserve(ReserveStockCommand command) {
        validateReservation(command);
        Map<UUID, Integer> quantities = aggregate(command.items());

        Instant now = Instant.now();
        Instant expiresAt = now.plus(reservationTtl);
        int inserted = stockReservationRepository.insertIfAbsent(command.orderId(), expiresAt, now);

        if (inserted == 0) {
            StockReservationEntity existing = findReservation(command.orderId());
            List<StockReservationItemEntity> existingItems = findItems(command.orderId());
            if (!matches(existingItems, quantities)) {
                meterRegistry.counter(
                        "products.stock.reservations",
                        "result", "conflict"
                ).increment();
                throw new ReservationConflictException(command.orderId(), existing.getStatus());
            }
            meterRegistry.counter(
                    "products.stock.reservations",
                    "result", "duplicate"
            ).increment();
            return toResult(existing, existingItems, true);
        }

        List<StockReservationItemEntity> items = quantities.entrySet().stream()
                .map(entry -> new StockReservationItemEntity(
                        UUID.randomUUID(),
                        command.orderId(),
                        entry.getKey(),
                        entry.getValue()
                ))
                .toList();
        stockReservationItemRepository.saveAll(items);

        validateProducts(quantities.keySet());

        Map<UUID, ProductStockEntity> stocks = lockStocks(quantities.keySet());
        List<InsufficientStockException.StockShortage> shortages = new ArrayList<>();
        for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
            ProductStockEntity stock = requireStock(stocks, entry.getKey());
            int requested = entry.getValue();
            if (stock.available() < requested) {
                shortages.add(new InsufficientStockException.StockShortage(
                        entry.getKey(),
                        requested,
                        stock.available()
                ));
            }
        }
        if (!shortages.isEmpty()) {
            meterRegistry.counter(
                    "products.stock.reservations",
                    "result", "insufficient"
            ).increment();
            throw new InsufficientStockException(shortages);
        }

        for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
            ProductStockEntity stock = requireStock(stocks, entry.getKey());
            int quantity = entry.getValue();
            stock.reserve(quantity, now);
            productStockRepository.save(stock);
            stockMovementRepository.save(new StockMovementEntity(
                    UUID.randomUUID(),
                    stock.getProductId(),
                    command.orderId(),
                    StockMovementType.RESERVED,
                    0,
                    quantity,
                    stock.getOnHandQuantity(),
                    stock.getReservedQuantity(),
                    stock.getStockVersion(),
                    null,
                    null,
                    now
            ));
        }

        StockReservationEntity reservation = findReservation(command.orderId());
        meterRegistry.counter(
                "products.stock.reservations",
                "result", "reserved"
        ).increment();
        return toResult(reservation, items, false);
    }

    @Transactional(readOnly = true)
    public ReservationResult get(UUID orderId) {
        StockReservationEntity reservation = findReservation(orderId);
        return toResult(reservation, findItems(orderId), false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReservationResult confirm(UUID orderId) {
        StockReservationEntity reservation = lockReservation(orderId);
        List<StockReservationItemEntity> items = findItems(orderId);
        return switch (reservation.getStatus()) {
            case CONFIRMED -> {
                meterRegistry.counter(
                        "products.stock.confirmations",
                        "result", "duplicate"
                ).increment();
                yield toResult(reservation, items, true);
            }
            case RELEASED, EXPIRED -> {
                meterRegistry.counter(
                        "products.stock.confirmations",
                        "result", "conflict"
                ).increment();
                throw new ReservationConflictException(orderId, reservation.getStatus());
            }
            case ACTIVE -> confirmActive(reservation, items, false);
        };
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReservationResult confirmLate(UUID orderId) {
        StockReservationEntity reservation = lockReservation(orderId);
        List<StockReservationItemEntity> items = findItems(orderId);
        return switch (reservation.getStatus()) {
            case CONFIRMED -> toResult(reservation, items, true);
            case RELEASED -> {
                meterRegistry.counter(
                        "products.stock.confirmations",
                        "result", "conflict"
                ).increment();
                throw new ReservationConflictException(orderId, reservation.getStatus());
            }
            case ACTIVE -> confirmActive(reservation, items, false);
            case EXPIRED -> confirmActive(reservation, items, true);
        };
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReservationResult release(UUID orderId) {
        StockReservationEntity reservation = lockReservation(orderId);
        List<StockReservationItemEntity> items = findItems(orderId);
        return switch (reservation.getStatus()) {
            case RELEASED, EXPIRED -> {
                meterRegistry.counter(
                        "products.stock.releases",
                        "result", "duplicate"
                ).increment();
                yield toResult(reservation, items, true);
            }
            case CONFIRMED -> {
                meterRegistry.counter(
                        "products.stock.releases",
                        "result", "conflict"
                ).increment();
                throw new ReservationConflictException(orderId, reservation.getStatus());
            }
            case ACTIVE -> releaseActive(reservation, items, StockMovementType.RELEASED, false);
        };
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expire(UUID orderId) {
        StockReservationEntity reservation = lockReservation(orderId);
        Instant now = Instant.now();
        if (reservation.getStatus() != ReservationStatus.ACTIVE
                || !reservation.isExpiredAt(now)) {
            return false;
        }
        List<StockReservationItemEntity> items = findItems(orderId);
        releaseActive(reservation, items, StockMovementType.EXPIRED, true);
        meterRegistry.counter("products.stock.expired").increment();
        return true;
    }

    private ReservationResult confirmActive(
            StockReservationEntity reservation,
            List<StockReservationItemEntity> items,
            boolean late
    ) {
        Instant now = Instant.now();
        Map<UUID, ProductStockEntity> stocks = lockStocks(productIds(items));
        if (late) {
            List<InsufficientStockException.StockShortage> shortages = new ArrayList<>();
            for (StockReservationItemEntity item : items) {
                ProductStockEntity stock = requireStock(stocks, item.getProductId());
                if (stock.available() < item.getQuantity()) {
                    shortages.add(new InsufficientStockException.StockShortage(
                            item.getProductId(),
                            item.getQuantity(),
                            stock.available()
                    ));
                }
            }
            if (!shortages.isEmpty()) {
                throw new InsufficientStockException(shortages);
            }
        }
        for (StockReservationItemEntity item : items) {
            ProductStockEntity stock = requireStock(stocks, item.getProductId());
            if (stock.getOnHandQuantity() < item.getQuantity()) {
                throw new StockInconsistencyException(
                        "On-hand stock is inconsistent for product " + item.getProductId()
                );
            }
            if (!late && stock.getReservedQuantity() < item.getQuantity()) {
                throw new StockInconsistencyException(
                        "Reserved stock is inconsistent for product " + item.getProductId()
                );
            }
            if (late) {
                stock.lateConfirm(item.getQuantity(), now);
            } else {
                stock.confirm(item.getQuantity(), now);
            }
            productStockRepository.save(stock);
            stockMovementRepository.save(new StockMovementEntity(
                    UUID.randomUUID(),
                    stock.getProductId(),
                    reservation.getOrderId(),
                    late ? StockMovementType.LATE_CONFIRMED : StockMovementType.CONFIRMED,
                    -item.getQuantity(),
                    late ? 0 : -item.getQuantity(),
                    stock.getOnHandQuantity(),
                    stock.getReservedQuantity(),
                    stock.getStockVersion(),
                    null,
                    null,
                    now
            ));
        }
        reservation.confirm(late, now);
        stockReservationRepository.save(reservation);
        meterRegistry.counter(
                "products.stock.confirmations",
                "result", late ? "late_confirmed" : "confirmed"
        ).increment();
        return toResult(reservation, items, false);
    }

    private ReservationResult releaseActive(
            StockReservationEntity reservation,
            List<StockReservationItemEntity> items,
            StockMovementType movementType,
            boolean expire
    ) {
        Instant now = Instant.now();
        Map<UUID, ProductStockEntity> stocks = lockStocks(productIds(items));
        for (StockReservationItemEntity item : items) {
            ProductStockEntity stock = requireStock(stocks, item.getProductId());
            if (stock.getReservedQuantity() < item.getQuantity()) {
                throw new StockInconsistencyException(
                        "Reserved stock is inconsistent for product " + item.getProductId()
                );
            }
            stock.release(item.getQuantity(), now);
            productStockRepository.save(stock);
            stockMovementRepository.save(new StockMovementEntity(
                    UUID.randomUUID(),
                    stock.getProductId(),
                    reservation.getOrderId(),
                    movementType,
                    0,
                    -item.getQuantity(),
                    stock.getOnHandQuantity(),
                    stock.getReservedQuantity(),
                    stock.getStockVersion(),
                    null,
                    null,
                    now
            ));
        }
        if (expire) {
            reservation.expire(now);
        } else {
            reservation.release(now);
        }
        stockReservationRepository.save(reservation);
        meterRegistry.counter(
                "products.stock.releases",
                "result", expire ? "expired" : "released"
        ).increment();
        return toResult(reservation, items, false);
    }

    private void validateReservation(ReserveStockCommand command) {
        if (command == null || command.orderId() == null) {
            throw new InvalidStockOperationException("orderId is required");
        }
        if (command.items() == null || command.items().isEmpty()) {
            throw new InvalidStockOperationException("reservation must contain at least one item");
        }
        for (ReserveStockCommand.ReserveStockItemCommand item : command.items()) {
            if (item == null || item.productId() == null) {
                throw new InvalidStockOperationException("productId is required");
            }
            if (item.quantity() <= 0 || item.quantity() > ProductService.MAX_QUANTITY) {
                throw new InvalidStockOperationException(
                        "quantity must be between 1 and " + ProductService.MAX_QUANTITY
                );
            }
        }
    }

    private Map<UUID, Integer> aggregate(
            List<ReserveStockCommand.ReserveStockItemCommand> items
    ) {
        Map<UUID, Integer> quantities = new TreeMap<>();
        for (ReserveStockCommand.ReserveStockItemCommand item : items) {
            long total = (long) quantities.getOrDefault(item.productId(), 0) + item.quantity();
            if (total > ProductService.MAX_QUANTITY) {
                throw new InvalidStockOperationException(
                        "total quantity for product " + item.productId()
                                + " exceeds " + ProductService.MAX_QUANTITY
                );
            }
            quantities.put(item.productId(), (int) total);
        }
        return quantities;
    }

    private void validateProducts(Iterable<UUID> productIds) {
        Map<UUID, ProductEntity> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(ProductEntity::getId, Function.identity()));
        for (UUID productId : productIds) {
            ProductEntity product = products.get(productId);
            if (product == null) {
                throw new ProductNotFoundException(productId);
            }
            if (!product.isActive()) {
                throw new ProductNotAvailableException(productId);
            }
        }
    }

    private Map<UUID, ProductStockEntity> lockStocks(Iterable<UUID> productIds) {
        List<UUID> ids = new ArrayList<>();
        productIds.forEach(ids::add);
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<ProductStockEntity> stocks = productStockRepository.lockAllByProductIdIn(ids);
        if (stocks.size() != ids.size()) {
            Map<UUID, ProductStockEntity> found = stocks.stream()
                    .collect(Collectors.toMap(ProductStockEntity::getProductId, Function.identity()));
            for (UUID productId : ids) {
                if (!found.containsKey(productId)) {
                    throw new StockNotInitializedException(productId);
                }
            }
        }
        return stocks.stream()
                .collect(Collectors.toMap(ProductStockEntity::getProductId, Function.identity()));
    }

    private ProductStockEntity requireStock(
            Map<UUID, ProductStockEntity> stocks,
            UUID productId
    ) {
        ProductStockEntity stock = stocks.get(productId);
        if (stock == null) {
            throw new StockNotInitializedException(productId);
        }
        return stock;
    }

    private StockReservationEntity findReservation(UUID orderId) {
        return stockReservationRepository.findById(orderId)
                .orElseThrow(() -> new ReservationNotFoundException(orderId));
    }

    private StockReservationEntity lockReservation(UUID orderId) {
        return stockReservationRepository.findLockedById(orderId)
                .orElseThrow(() -> new ReservationNotFoundException(orderId));
    }

    private List<StockReservationItemEntity> findItems(UUID orderId) {
        return stockReservationItemRepository.findAllByOrderIdOrderByProductId(orderId);
    }

    private List<UUID> productIds(List<StockReservationItemEntity> items) {
        return items.stream().map(StockReservationItemEntity::getProductId).toList();
    }

    private boolean matches(
            List<StockReservationItemEntity> existing,
            Map<UUID, Integer> requested
    ) {
        if (existing.size() != requested.size()) {
            return false;
        }
        for (StockReservationItemEntity item : existing) {
            if (!requested.containsKey(item.getProductId())
                    || requested.get(item.getProductId()) != item.getQuantity()) {
                return false;
            }
        }
        return true;
    }

    private ReservationResult toResult(
            StockReservationEntity reservation,
            List<StockReservationItemEntity> items,
            boolean replayed
    ) {
        List<ReservationResult.ReservationItemResult> resultItems = items.stream()
                .map(item -> new ReservationResult.ReservationItemResult(
                        item.getProductId(),
                        item.getQuantity()
                ))
                .toList();
        return new ReservationResult(
                reservation.getOrderId(),
                reservation.getStatus(),
                resultItems,
                reservation.getExpiresAt(),
                reservation.isConfirmedLate(),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt(),
                replayed
        );
    }
}
