package com.example.cart.application;

import com.example.cart.repository.CartRepository;
import com.example.cart.repository.CartRepository.CartItemRow;
import com.example.cart.repository.CartRepository.CartRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class CartService {

    public static final int MAX_QUANTITY = 999;
    public static final int MAX_ITEMS = 100;

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");

    private final CartRepository cartRepository;
    private final CartMetrics metrics;

    public CartService(CartRepository cartRepository, CartMetrics metrics) {
        this.cartRepository = cartRepository;
        this.metrics = metrics;
    }

    @Transactional(readOnly = true)
    public CartResult getCart(UUID customerId) {
        return loadCart(requireCustomerId(customerId));
    }

    @Transactional
    public CartResult addItem(UUID customerId, AddCartItemCommand command) {
        requireCustomerId(customerId);
        Objects.requireNonNull(command, "command must not be null");
        UUID productId = requireProductId(command.productId());
        validateQuantity(command.quantity());
        String currency = validateCurrency(command.currency());

        lockOrCreateCart(customerId, currency);
        Optional<CartItemRow> existing = cartRepository.findItem(customerId, productId);
        if (existing.isPresent()) {
            long newQuantity = (long) existing.get().quantity() + command.quantity();
            if (newQuantity > MAX_QUANTITY) {
                throw quantityExceeded(newQuantity);
            }
            cartRepository.updateItemQuantity(customerId, productId, (int) newQuantity);
        } else {
            if (cartRepository.countItems(customerId) >= MAX_ITEMS) {
                throw itemLimitExceeded();
            }
            cartRepository.insertItem(customerId, productId, command.quantity());
        }
        cartRepository.touchCart(customerId);
        metrics.changed("add");
        return loadCart(customerId);
    }

    @Transactional
    public CartResult setItem(UUID customerId, UUID productId, SetCartItemCommand command) {
        requireCustomerId(customerId);
        requireProductId(productId);
        Objects.requireNonNull(command, "command must not be null");
        validateQuantity(command.quantity());
        String currency = validateCurrency(command.currency());

        lockOrCreateCart(customerId, currency);
        Optional<CartItemRow> existing = cartRepository.findItem(customerId, productId);
        if (existing.isPresent()) {
            if (existing.get().quantity() == command.quantity()) {
                return loadCart(customerId);
            }
            cartRepository.updateItemQuantity(customerId, productId, command.quantity());
        } else {
            if (cartRepository.countItems(customerId) >= MAX_ITEMS) {
                throw itemLimitExceeded();
            }
            cartRepository.insertItem(customerId, productId, command.quantity());
        }
        cartRepository.touchCart(customerId);
        metrics.changed("set");
        return loadCart(customerId);
    }

    @Transactional
    public CartResult removeItem(UUID customerId, UUID productId) {
        requireCustomerId(customerId);
        requireProductId(productId);

        Optional<CartRow> cart = cartRepository.findCartForUpdate(customerId);
        if (cart.isEmpty()) {
            return emptyCart(customerId);
        }
        int deleted = cartRepository.deleteItem(customerId, productId);
        if (deleted > 0) {
            if (cartRepository.countItems(customerId) == 0) {
                cartRepository.deleteCart(customerId);
            } else {
                cartRepository.touchCart(customerId);
            }
            metrics.changed("remove");
        }
        return loadCart(customerId);
    }

    @Transactional
    public CartResult clearCart(UUID customerId) {
        requireCustomerId(customerId);
        Optional<CartRow> cart = cartRepository.findCartForUpdate(customerId);
        if (cart.isPresent()) {
            cartRepository.deleteCart(customerId);
            metrics.changed("clear");
        }
        return emptyCart(customerId);
    }

    @Transactional
    public CartResult mergeCart(UUID customerId, MergeCartCommand command) {
        requireCustomerId(customerId);
        Objects.requireNonNull(command, "command must not be null");
        String currency = validateCurrency(command.currency());
        if (command.items() == null || command.items().isEmpty()
                || command.items().size() > MAX_ITEMS) {
            throw new InvalidCartException(
                    "items must contain between 1 and " + MAX_ITEMS + " entries"
            );
        }

        Map<UUID, Integer> requested = new LinkedHashMap<>();
        for (MergeCartCommand.MergeCartItemCommand item : command.items()) {
            if (item == null) {
                throw new InvalidCartException("merge item must not be null");
            }
            UUID productId = requireProductId(item.productId());
            validateQuantity(item.quantity());
            requested.merge(productId, item.quantity(), Math::max);
        }

        lockOrCreateCart(customerId, currency);
        Map<UUID, Integer> existing = new LinkedHashMap<>();
        for (CartItemRow row : cartRepository.findItems(customerId)) {
            existing.put(row.productId(), row.quantity());
        }
        int newLines = (int) requested.keySet().stream()
                .filter(productId -> !existing.containsKey(productId))
                .count();
        if (existing.size() + newLines > MAX_ITEMS) {
            throw itemLimitExceeded();
        }

        boolean changed = false;
        for (Map.Entry<UUID, Integer> entry : requested.entrySet()) {
            UUID productId = entry.getKey();
            int incoming = entry.getValue();
            Integer current = existing.get(productId);
            if (current == null) {
                cartRepository.insertItem(customerId, productId, incoming);
                changed = true;
            } else if (incoming > current) {
                cartRepository.updateItemQuantity(customerId, productId, incoming);
                changed = true;
            }
        }
        if (changed) {
            cartRepository.touchCart(customerId);
            metrics.changed("merge");
        }
        return loadCart(customerId);
    }

    @Transactional
    public int cleanupExpired(Duration ttl, int batchSize) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException("batchSize must be between 1 and 1000");
        }
        int deleted = cartRepository.deleteExpired(Instant.now().minus(ttl), batchSize);
        metrics.expired(deleted);
        return deleted;
    }

    private void lockOrCreateCart(UUID customerId, String currency) {
        for (int attempt = 0; attempt < 3; attempt++) {
            cartRepository.insertCartIfAbsent(customerId, currency);
            Optional<CartRow> locked = cartRepository.findCartForUpdate(customerId);
            if (locked.isPresent()) {
                CartRow cart = locked.get();
                if (!cart.currency().equals(currency)) {
                    throw new CartCurrencyConflictException(
                            "Cart currency " + cart.currency()
                                    + " does not match product currency " + currency
                    );
                }
                return;
            }
        }
        throw new IllegalStateException("Cart row is missing: " + customerId);
    }

    private CartResult loadCart(UUID customerId) {
        return cartRepository.findCartWithItems(customerId)
                .map(snapshot -> {
                    List<CartItemResult> items = snapshot.items().stream()
                            .map(row -> new CartItemResult(
                                    row.productId(),
                                    row.quantity(),
                                    row.addedAt(),
                                    row.updatedAt()
                            ))
                            .toList();
                    if (items.isEmpty()) {
                        return emptyCart(customerId);
                    }
                    int totalQuantity = items.stream().mapToInt(CartItemResult::quantity).sum();
                    return new CartResult(
                            customerId,
                            snapshot.cart().currency(),
                            items,
                            totalQuantity,
                            snapshot.cart().updatedAt()
                    );
                })
                .orElseGet(() -> emptyCart(customerId));
    }

    private CartResult emptyCart(UUID customerId) {
        return new CartResult(customerId, null, List.of(), 0, null);
    }

    private UUID requireCustomerId(UUID customerId) {
        if (customerId == null) {
            throw new InvalidCartException("customerId is required");
        }
        return customerId;
    }

    private UUID requireProductId(UUID productId) {
        if (productId == null) {
            throw new InvalidCartException("productId is required");
        }
        return productId;
    }

    private void validateQuantity(int quantity) {
        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw new InvalidCartException("quantity must be between 1 and " + MAX_QUANTITY);
        }
    }

    private String validateCurrency(String currency) {
        if (currency == null || !CURRENCY_PATTERN.matcher(currency).matches()) {
            throw new InvalidCartException("currency must be a three-letter uppercase code");
        }
        return currency;
    }

    private CartQuantityExceededException quantityExceeded(long quantity) {
        return new CartQuantityExceededException(
                "Cart item quantity " + quantity + " exceeds maximum " + MAX_QUANTITY
        );
    }

    private CartItemLimitExceededException itemLimitExceeded() {
        return new CartItemLimitExceededException(
                "Cart cannot contain more than " + MAX_ITEMS + " distinct products"
        );
    }
}
