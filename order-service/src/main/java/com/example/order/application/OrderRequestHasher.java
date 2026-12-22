package com.example.order.application;

import com.example.order.domain.OrderEntity;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Component
public class OrderRequestHasher {

    public static final int VERSION = 2;

    private final JsonMapper jsonMapper;

    public OrderRequestHasher(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public String hash(CreateOrderCommand command) {
        List<CanonicalItem> items = command.items().stream()
                .map(item -> new CanonicalItem(item.productId(), item.quantity()))
                .toList();
        return hash(new CanonicalOrder(
                VERSION,
                command.customerId(),
                command.paymentMethodId(),
                command.currency().toUpperCase(Locale.ROOT),
                items
        ));
    }

    public boolean matches(OrderEntity order, CreateOrderCommand command, String requestHash) {
        if (order.getRequestHash() != null && order.getRequestHashVersion() >= VERSION) {
            return order.getRequestHash().equals(requestHash);
        }

        // Legacy v1 hashes included client-provided name and price. Those fields no
        // longer exist in the request, so compare the immutable request identity
        // against the persisted order without re-pricing it from today's catalog.
        if (!Objects.equals(order.getCustomerId(), command.customerId())
                || !Objects.equals(order.getPaymentMethodId(), command.paymentMethodId())
                || !order.getCurrency().equalsIgnoreCase(command.currency())
                || order.getItems().size() != command.items().size()) {
            return false;
        }

        List<CreateOrderItemCommand> requestedItems = command.items();
        return order.getItems().stream()
                .sorted(java.util.Comparator.comparingInt(item -> item.getId().getLineNumber()))
                .allMatch(persisted -> {
                    int line = persisted.getId().getLineNumber() - 1;
                    CreateOrderItemCommand requested = requestedItems.get(line);
                    return persisted.getProductId().equals(requested.productId())
                            && persisted.getQuantity() == requested.quantity();
                });
    }

    private String hash(CanonicalOrder order) {
        try {
            byte[] canonical = jsonMapper.writeValueAsBytes(order);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical));
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not hash order request", exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private record CanonicalOrder(
            int version,
            UUID customerId,
            UUID paymentMethodId,
            String currency,
            List<CanonicalItem> items
    ) {
    }

    private record CanonicalItem(UUID productId, int quantity) {
    }
}
