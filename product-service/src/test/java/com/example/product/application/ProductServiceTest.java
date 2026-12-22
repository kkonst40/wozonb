package com.example.product.application;

import com.example.product.domain.ProductEntity;
import com.example.product.domain.ProductStockEntity;
import com.example.product.domain.StockMovementEntity;
import com.example.product.repository.ProductRepository;
import com.example.product.repository.ProductStockRepository;
import com.example.product.repository.StockMovementRepository;
import com.example.product.seller.SellerDirectoryClient;
import com.example.product.seller.SellerDirectoryUnavailableException;
import com.example.product.seller.SellerNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductServiceTest {

    private static final UUID PRODUCT_ID = UUID.randomUUID();
    private static final UUID SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final ProductStockRepository productStockRepository = mock(ProductStockRepository.class);
    private final StockMovementRepository stockMovementRepository = mock(StockMovementRepository.class);
    private final SellerDirectoryClient sellerDirectoryClient = mock(SellerDirectoryClient.class);
    private final ProductService productService = new ProductService(
            productRepository,
            productStockRepository,
            stockMovementRepository,
            sellerDirectoryClient
    );

    @BeforeEach
    void defaultStubs() {
        when(productStockRepository.findById(PRODUCT_ID))
                .thenReturn(Optional.of(stock(10, null)));
        when(productStockRepository.findAllByProductIdIn(any()))
                .thenReturn(List.of(stock(10, null)));
        when(productStockRepository.saveAndFlush(any(ProductStockEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createsValidProduct() {
        when(productRepository.existsBySku("COFFEE")).thenReturn(false);
        when(productRepository.saveAndFlush(any(ProductEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ProductResult result = productService.create(command("COFFEE", "Coffee", "21.25", "USD"));

        assertEquals("COFFEE", result.sku());
        assertEquals(SELLER_ID, result.sellerId());
        assertEquals("Coffee", result.name());
        assertEquals(0, new BigDecimal("21.25").compareTo(result.unitPrice()));
        assertTrue(result.active());
        assertEquals(10, result.availableQuantity());
        verify(sellerDirectoryClient).requireSeller(SELLER_ID);
        verify(stockMovementRepository).save(any(StockMovementEntity.class));
    }

    @Test
    void creatingWithZeroInitialQuantityDoesNotRecordMovement() {
        when(productRepository.existsBySku("COFFEE")).thenReturn(false);
        when(productRepository.saveAndFlush(any(ProductEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        CreateProductCommand command = new CreateProductCommand(
                "COFFEE",
                SELLER_ID,
                "Coffee",
                "Description",
                new BigDecimal("21.25"),
                "USD",
                true,
                0,
                null
        );

        ProductResult result = productService.create(command);

        assertEquals(0, result.availableQuantity());
        verify(stockMovementRepository, never()).save(any());
    }

    @Test
    void rejectsProductForUnknownSellerWithoutPersisting() {
        when(productRepository.existsBySku("COFFEE")).thenReturn(false);
        org.mockito.Mockito.doThrow(new SellerNotFoundException(SELLER_ID))
                .when(sellerDirectoryClient).requireSeller(SELLER_ID);

        assertThrows(
                SellerNotFoundException.class,
                () -> productService.create(command("COFFEE", "Coffee", "21.25", "USD"))
        );
        verify(productRepository, never()).saveAndFlush(any());
        verify(productStockRepository, never()).saveAndFlush(any(ProductStockEntity.class));
    }

    @Test
    void propagatesSellerDirectoryUnavailableWithoutPersisting() {
        when(productRepository.existsBySku("COFFEE")).thenReturn(false);
        org.mockito.Mockito.doThrow(new SellerDirectoryUnavailableException("seller down"))
                .when(sellerDirectoryClient).requireSeller(SELLER_ID);

        assertThrows(
                SellerDirectoryUnavailableException.class,
                () -> productService.create(command("COFFEE", "Coffee", "21.25", "USD"))
        );
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsMissingSellerIdWithoutCallingDirectory() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(new CreateProductCommand(
                        "COFFEE",
                        null,
                        "Coffee",
                        "Description",
                        new BigDecimal("21.25"),
                        "USD",
                        true,
                        0,
                        null
                ))
        );
        verify(sellerDirectoryClient, never()).requireSeller(any());
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsInvalidSku() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(command("coffee", "Coffee", "21.25", "USD"))
        );
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsBlankName() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(command("COFFEE", " ", "21.25", "USD"))
        );
    }

    @Test
    void rejectsNameLongerThanLimit() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(command("COFFEE", "x".repeat(256), "21.25", "USD"))
        );
    }

    @Test
    void rejectsNonPositivePrice() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(command("COFFEE", "Coffee", "0.00", "USD"))
        );
    }

    @Test
    void rejectsPriceWithMoreThanTwoDecimals() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(command("COFFEE", "Coffee", "21.255", "USD"))
        );
    }

    @Test
    void rejectsInvalidCurrency() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(command("COFFEE", "Coffee", "21.25", "usd"))
        );
    }

    @Test
    void rejectsDescriptionLongerThanLimit() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(new CreateProductCommand(
                        "COFFEE",
                        SELLER_ID,
                        "Coffee",
                        "x".repeat(2001),
                        new BigDecimal("21.25"),
                        "USD",
                        true,
                        0,
                        null
                ))
        );
    }

    @Test
    void rejectsPriceAboveMaximum() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.create(command("COFFEE", "Coffee", "10000000000.00", "USD"))
        );
    }

    @Test
    void rejectsOutOfRangeInitialQuantityAndLowStockThreshold() {
        for (int invalid : new int[]{-1, ProductService.MAX_QUANTITY + 1}) {
            assertThrows(
                    InvalidProductException.class,
                    () -> productService.create(new CreateProductCommand(
                            "COFFEE",
                            SELLER_ID,
                            "Coffee",
                            null,
                            new BigDecimal("21.25"),
                            "USD",
                            true,
                            invalid,
                            null
                    ))
            );
            assertThrows(
                    InvalidProductException.class,
                    () -> productService.create(new CreateProductCommand(
                            "COFFEE",
                            SELLER_ID,
                            "Coffee",
                            null,
                            new BigDecimal("21.25"),
                            "USD",
                            true,
                            0,
                            invalid
                    ))
            );
        }
    }

    @Test
    void rejectsDuplicateSkuBeforeCallingSellerDirectory() {
        when(productRepository.existsBySku("COFFEE")).thenReturn(true);

        assertThrows(
                DuplicateSkuException.class,
                () -> productService.create(command("COFFEE", "Coffee", "21.25", "USD"))
        );
        verify(productRepository, never()).saveAndFlush(any());
        verify(sellerDirectoryClient, never()).requireSeller(any());
    }

    @Test
    void translatesDataIntegrityViolationToDuplicateSku() {
        when(productRepository.existsBySku("COFFEE")).thenReturn(false);
        when(productRepository.saveAndFlush(any(ProductEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThrows(
                DuplicateSkuException.class,
                () -> productService.create(command("COFFEE", "Coffee", "21.25", "USD"))
        );
    }

    @Test
    void updatesProductWhenVersionMatches() {
        ProductEntity entity = product();
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(entity));
        when(productRepository.saveAndFlush(entity)).thenReturn(entity);
        when(productStockRepository.updateLowStockThreshold(any(), any(), any())).thenReturn(1);
        when(productStockRepository.findById(PRODUCT_ID))
                .thenReturn(Optional.of(stock(10, 2)));

        ProductResult result = productService.update(
                PRODUCT_ID,
                new UpdateProductCommand("Tea", "Green tea", new BigDecimal("9.50"), "USD", true, 2, 0)
        );

        assertEquals("Tea", result.name());
        assertEquals(0, new BigDecimal("9.50").compareTo(result.unitPrice()));
        assertEquals(2, result.lowStockThreshold());
    }

    @Test
    void rejectsStaleVersion() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product()));

        assertThrows(
                ProductVersionConflictException.class,
                () -> productService.update(
                        PRODUCT_ID,
                        new UpdateProductCommand("Tea", null, new BigDecimal("9.50"), "USD", true, null, 1)
                )
        );
        verify(productRepository, never()).saveAndFlush(any());
    }

    @Test
    void translatesOptimisticLockFailureOnUpdateToVersionConflict() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product()));
        when(productRepository.saveAndFlush(any(ProductEntity.class)))
                .thenThrow(new OptimisticLockingFailureException("concurrent update"));

        assertThrows(
                ProductVersionConflictException.class,
                () -> productService.update(
                        PRODUCT_ID,
                        new UpdateProductCommand("Tea", null, new BigDecimal("9.50"), "USD", true, null, 0)
                )
        );
    }

    @Test
    void rejectsUpdateWhenStockRowIsMissing() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product()));
        when(productRepository.saveAndFlush(any(ProductEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(productStockRepository.updateLowStockThreshold(any(), any(), any())).thenReturn(0);

        assertThrows(
                StockNotInitializedException.class,
                () -> productService.update(
                        PRODUCT_ID,
                        new UpdateProductCommand("Tea", null, new BigDecimal("9.50"), "USD", true, null, 0)
                )
        );
    }

    @Test
    void rejectsNegativeVersionOnUpdate() {
        assertThrows(
                InvalidProductException.class,
                () -> productService.update(
                        PRODUCT_ID,
                        new UpdateProductCommand("Tea", null, new BigDecimal("9.50"), "USD", true, null, -1)
                )
        );
        verify(productRepository, never()).findById(any());
    }

    @Test
    void rejectsUpdateForUnknownProduct() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.empty());

        assertThrows(
                ProductNotFoundException.class,
                () -> productService.update(
                        PRODUCT_ID,
                        new UpdateProductCommand("Tea", null, new BigDecimal("9.50"), "USD", true, null, 0)
                )
        );
    }

    @Test
    void deactivatesProduct() {
        ProductEntity entity = product();
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(entity));
        when(productRepository.saveAndFlush(entity)).thenReturn(entity);

        productService.deactivate(PRODUCT_ID);

        assertFalse(entity.isActive());
    }

    @Test
    void translatesOptimisticLockFailureOnDeactivateToVersionConflict() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product()));
        when(productRepository.saveAndFlush(any(ProductEntity.class)))
                .thenThrow(new OptimisticLockingFailureException("concurrent update"));

        assertThrows(
                ProductVersionConflictException.class,
                () -> productService.deactivate(PRODUCT_ID)
        );
    }

    @Test
    void rejectsDeactivateForUnknownProduct() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class, () -> productService.deactivate(PRODUCT_ID));
    }

    @Test
    void returnsNotFoundForUnknownProduct() {
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class, () -> productService.get(PRODUCT_ID));
    }

    @Test
    void looksUpProductsByIds() {
        when(productRepository.findAllById(List.of(PRODUCT_ID))).thenReturn(List.of(product()));

        List<ProductResult> results = productService.lookup(List.of(PRODUCT_ID));

        assertEquals(1, results.size());
        assertEquals("COFFEE", results.getFirst().sku());
        assertEquals(10, results.getFirst().availableQuantity());
    }

    @Test
    void lookupFailsWhenStockRowIsMissing() {
        when(productRepository.findAllById(List.of(PRODUCT_ID))).thenReturn(List.of(product()));
        when(productStockRepository.findAllByProductIdIn(any())).thenReturn(List.of());

        assertThrows(
                StockNotInitializedException.class,
                () -> productService.lookup(List.of(PRODUCT_ID))
        );
    }

    @Test
    void listsProductsThroughSpecificationAndMapsPage() {
        Page<ProductEntity> page = new PageImpl<>(
                List.of(product()),
                PageRequest.of(0, 20),
                1
        );
        when(productRepository.findAll(org.mockito.ArgumentMatchers.<Specification<ProductEntity>>any(),
                any(Pageable.class))).thenReturn(page);

        ProductPageResult result = productService.list(
                true,
                SELLER_ID,
                "  coffee  ",
                PageRequest.of(0, 20)
        );

        assertEquals(1, result.items().size());
        assertEquals(0, result.page());
        assertEquals(20, result.size());
        assertEquals(1, result.totalElements());
        assertEquals(1, result.totalPages());
    }

    @Test
    void acceptsBlankQueryAndRejectsQueryLongerThanLimit() {
        Page<ProductEntity> empty = Page.empty(PageRequest.of(0, 20));
        when(productRepository.findAll(org.mockito.ArgumentMatchers.<Specification<ProductEntity>>any(),
                any(Pageable.class))).thenReturn(empty);

        ProductPageResult blankQuery = productService.list(
                null,
                null,
                "   ",
                PageRequest.of(0, 20)
        );
        assertTrue(blankQuery.items().isEmpty());

        assertThrows(
                InvalidProductException.class,
                () -> productService.list(
                        null,
                        null,
                        "x".repeat(101),
                        PageRequest.of(0, 20)
                )
        );
    }

    private CreateProductCommand command(String sku, String name, String price, String currency) {
        return new CreateProductCommand(
                sku,
                SELLER_ID,
                name,
                "Description",
                new BigDecimal(price),
                currency,
                true,
                10,
                null
        );
    }

    private ProductEntity product() {
        return new ProductEntity(
                PRODUCT_ID,
                "COFFEE",
                SELLER_ID,
                "Coffee",
                "Roasted coffee beans",
                new BigDecimal("21.25"),
                "USD",
                true,
                NOW
        );
    }

    private ProductStockEntity stock(int onHand, Integer lowStockThreshold) {
        return new ProductStockEntity(PRODUCT_ID, onHand, lowStockThreshold, NOW);
    }
}
