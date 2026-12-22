package com.example.order.catalog;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component("stubProductCatalog")
public class StubProductCatalog implements ProductCatalog {

    public static final UUID COFFEE_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    public static final UUID TEA_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    public static final UUID TRAVEL_MUG_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    public static final UUID COFFEE_SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    public static final UUID TEA_SELLER_ID = UUID.fromString("88888888-8888-4888-8888-888888888888");
    public static final UUID MUG_SELLER_ID = UUID.fromString("99999999-9999-4999-8999-999999999999");

    private static final Map<UUID, CatalogProduct> PRODUCTS = Map.of(
            COFFEE_ID, new CatalogProduct(
                    COFFEE_ID, "Coffee", new BigDecimal("21.25"), "USD", true, COFFEE_SELLER_ID),
            TEA_ID, new CatalogProduct(
                    TEA_ID, "Tea", new BigDecimal("8.50"), "USD", true, TEA_SELLER_ID),
            TRAVEL_MUG_ID, new CatalogProduct(
                    TRAVEL_MUG_ID, "Travel mug", new BigDecimal("12.00"), "USD", true, MUG_SELLER_ID)
    );

    @Override
    public List<CatalogProduct> findByIds(Collection<UUID> productIds) {
        Objects.requireNonNull(productIds, "productIds must not be null");
        return productIds.stream()
                .distinct()
                .map(PRODUCTS::get)
                .filter(Objects::nonNull)
                .toList();
    }
}
