package com.example.product.application;

import com.example.product.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ProductServiceIntegrationTest {

    private static final UUID COFFEE_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID TEA_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");

    @Autowired
    private ProductService productService;

    @Test
    void readsSeededProducts() {
        ProductResult coffee = productService.get(COFFEE_ID);

        assertEquals("COFFEE", coffee.sku());
        assertEquals("Coffee", coffee.name());
        assertEquals(0, new BigDecimal("21.25").compareTo(coffee.unitPrice()));
        assertEquals("USD", coffee.currency());
        assertTrue(coffee.active());
        assertEquals(1_000_000, coffee.availableQuantity());

        List<ProductResult> found = productService.lookup(
                List.of(COFFEE_ID, TEA_ID, UUID.randomUUID())
        );

        assertEquals(2, found.size());
    }

    @Test
    void createsUpdatesDeactivatesAndListsProduct() {
        String sku = "INT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ProductResult created = productService.create(new CreateProductCommand(
                sku,
                SELLER_ID,
                "Integration product",
                "Created by integration test",
                new BigDecimal("10.00"),
                "USD",
                true,
                25,
                5
        ));

        assertEquals(0L, created.version());
        assertTrue(created.active());
        assertEquals(25, created.availableQuantity());
        assertEquals(5, created.lowStockThreshold());
        assertFalse(created.lowStock());

        ProductResult updated = productService.update(
                created.id(),
                new UpdateProductCommand(
                        "Integration product updated",
                        "Updated by integration test",
                        new BigDecimal("12.50"),
                        "USD",
                        true,
                        20,
                        0L
                )
        );

        assertEquals("Integration product updated", updated.name());
        assertEquals(0, new BigDecimal("12.50").compareTo(updated.unitPrice()));
        assertEquals(1L, updated.version());
        assertEquals(20, updated.lowStockThreshold());
        assertFalse(updated.lowStock());

        ProductPageResult page = productService.list(true, null, PageRequest.of(0, 100));
        assertTrue(page.items().stream().anyMatch(item -> item.id().equals(created.id())));

        productService.deactivate(created.id());

        ProductResult deactivated = productService.get(created.id());
        assertFalse(deactivated.active());

        List<ProductResult> lookup = productService.lookup(List.of(created.id()));
        assertEquals(1, lookup.size());
        assertFalse(lookup.getFirst().active());
    }

    @Test
    void filtersProductsBySeller() {
        String sku = "SEL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID sellerId = UUID.randomUUID();
        productService.create(new CreateProductCommand(
                sku,
                sellerId,
                "Seller product",
                null,
                new BigDecimal("5.00"),
                "USD",
                true,
                1,
                null
        ));

        ProductPageResult page = productService.list(null, sellerId, PageRequest.of(0, 100));

        assertEquals(1, page.items().size());
        assertEquals(sellerId, page.items().getFirst().sellerId());
    }

    @Test
    void rejectsDuplicateSku() {
        String sku = "DUP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        CreateProductCommand command = new CreateProductCommand(
                sku,
                SELLER_ID,
                "Duplicate",
                null,
                new BigDecimal("10.00"),
                "USD",
                true,
                0,
                null
        );

        productService.create(command);

        assertThrows(DuplicateSkuException.class, () -> productService.create(command));
    }

    @Test
    void rejectsStaleVersion() {
        String sku = "VER-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ProductResult created = productService.create(new CreateProductCommand(
                sku,
                SELLER_ID,
                "Versioned",
                null,
                new BigDecimal("10.00"),
                "USD",
                true,
                10,
                null
        ));

        assertThrows(
                ProductVersionConflictException.class,
                () -> productService.update(
                        created.id(),
                        new UpdateProductCommand(
                                "Versioned updated",
                                null,
                                new BigDecimal("11.00"),
                                "USD",
                                true,
                                null,
                                99L
                        )
                )
        );
    }

    @Test
    void returnsNotFoundForUnknownProduct() {
        assertThrows(ProductNotFoundException.class, () -> productService.get(UUID.randomUUID()));
    }
}
