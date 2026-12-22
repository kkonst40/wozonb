package com.example.product.application;

import com.example.product.domain.ProductEntity;
import com.example.product.domain.ProductStockEntity;
import com.example.product.domain.StockMovementEntity;
import com.example.product.domain.StockMovementType;
import com.example.product.repository.ProductRepository;
import com.example.product.repository.ProductStockRepository;
import com.example.product.repository.StockMovementRepository;
import com.example.product.seller.SellerDirectoryClient;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class ProductService {

    public static final int MAX_QUANTITY = 1_000_000_000;

    private static final Pattern SKU_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{1,63}$");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");

    private final ProductRepository productRepository;
    private final ProductStockRepository productStockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final SellerDirectoryClient sellerDirectoryClient;

    public ProductService(
            ProductRepository productRepository,
            ProductStockRepository productStockRepository,
            StockMovementRepository stockMovementRepository,
            SellerDirectoryClient sellerDirectoryClient
    ) {
        this.productRepository = productRepository;
        this.productStockRepository = productStockRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.sellerDirectoryClient = sellerDirectoryClient;
    }

    @Transactional(readOnly = true)
    public ProductResult get(UUID productId) {
        ProductEntity product = find(productId);
        return toResult(product, findStock(productId));
    }

    @Transactional(readOnly = true)
    public List<ProductResult> lookup(Collection<UUID> productIds) {
        Objects.requireNonNull(productIds, "productIds must not be null");
        List<ProductEntity> products = productRepository.findAllById(productIds);
        Map<UUID, ProductStockEntity> stocks = findStocks(products);
        return products.stream()
                .map(product -> toResult(product, requireStock(stocks, product.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductPageResult list(Boolean active, UUID sellerId, Pageable pageable) {
        return list(active, sellerId, null, pageable);
    }

    @Transactional(readOnly = true)
    public ProductPageResult list(Boolean active, UUID sellerId, String query, Pageable pageable) {
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim();
        if (normalizedQuery != null && normalizedQuery.length() > 100) {
            throw new InvalidProductException("q must be at most 100 characters");
        }
        Specification<ProductEntity> specification = (root, criteriaQuery, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            if (sellerId != null) {
                predicates.add(cb.equal(root.get("sellerId"), sellerId));
            }
            if (normalizedQuery != null) {
                String pattern = "%" + escapeLike(normalizedQuery.toLowerCase(Locale.ROOT)) + "%";
                Predicate nameMatch = cb.like(cb.lower(root.get("name")), pattern, '\\');
                Predicate skuMatch = cb.like(cb.lower(root.get("sku")), pattern, '\\');
                predicates.add(cb.or(nameMatch, skuMatch));
            }
            return predicates.isEmpty()
                    ? cb.conjunction()
                    : cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<ProductEntity> page = productRepository.findAll(specification, pageable);
        Map<UUID, ProductStockEntity> stocks = findStocks(page.getContent());
        return new ProductPageResult(
                page.getContent().stream()
                        .map(product -> toResult(product, requireStock(stocks, product.getId())))
                        .toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }

    private String escapeLike(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    @Transactional
    public ProductResult create(CreateProductCommand command) {
        validateSku(command.sku());
        if (command.sellerId() == null) {
            throw new InvalidProductException("sellerId must not be null");
        }
        validateDetails(command.name(), command.description(), command.unitPrice(), command.currency());
        int initialQuantity = validateQuantity(command.initialQuantity(), "initialQuantity");
        validateLowStockThreshold(command.lowStockThreshold());
        if (productRepository.existsBySku(command.sku())) {
            throw new DuplicateSkuException(command.sku());
        }
        sellerDirectoryClient.requireSeller(command.sellerId());

        Instant now = Instant.now();
        ProductEntity entity = new ProductEntity(
                UUID.randomUUID(),
                command.sku(),
                command.sellerId(),
                command.name(),
                command.description(),
                command.unitPrice(),
                command.currency(),
                command.active(),
                now
        );
        try {
            productRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateSkuException(command.sku());
        }

        ProductStockEntity stock = new ProductStockEntity(
                entity.getId(),
                initialQuantity,
                command.lowStockThreshold(),
                now
        );
        productStockRepository.saveAndFlush(stock);
        if (initialQuantity > 0) {
            stockMovementRepository.save(new StockMovementEntity(
                    UUID.randomUUID(),
                    entity.getId(),
                    null,
                    StockMovementType.INITIAL,
                    initialQuantity,
                    0,
                    initialQuantity,
                    0,
                    stock.getStockVersion(),
                    "Initial quantity",
                    null,
                    now
            ));
        }
        return toResult(entity, stock);
    }

    @Transactional
    public ProductResult update(UUID productId, UpdateProductCommand command) {
        if (command.version() < 0) {
            throw new InvalidProductException("version must not be negative");
        }
        validateDetails(command.name(), command.description(), command.unitPrice(), command.currency());
        validateLowStockThreshold(command.lowStockThreshold());
        ProductEntity entity = find(productId);
        if (entity.getVersion() != command.version()) {
            throw new ProductVersionConflictException(productId);
        }
        Instant now = Instant.now();
        entity.updateDetails(
                command.name(),
                command.description(),
                command.unitPrice(),
                command.currency(),
                command.active(),
                now
        );
        try {
            productRepository.saveAndFlush(entity);
        } catch (OptimisticLockingFailureException exception) {
            throw new ProductVersionConflictException(productId);
        }
        int updated = productStockRepository.updateLowStockThreshold(
                productId,
                command.lowStockThreshold(),
                now
        );
        if (updated != 1) {
            throw new StockNotInitializedException(productId);
        }
        return toResult(entity, findStock(productId));
    }

    @Transactional
    public void deactivate(UUID productId) {
        ProductEntity entity = find(productId);
        entity.deactivate(Instant.now());
        try {
            productRepository.saveAndFlush(entity);
        } catch (OptimisticLockingFailureException exception) {
            throw new ProductVersionConflictException(productId);
        }
    }

    private ProductEntity find(UUID productId) {
        return productRepository.findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    }

    private ProductStockEntity findStock(UUID productId) {
        return productStockRepository.findById(productId)
                .orElseThrow(() -> new StockNotInitializedException(productId));
    }

    private Map<UUID, ProductStockEntity> findStocks(Collection<ProductEntity> products) {
        List<UUID> ids = products.stream().map(ProductEntity::getId).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return productStockRepository.findAllByProductIdIn(ids).stream()
                .collect(Collectors.toMap(ProductStockEntity::getProductId, Function.identity()));
    }

    private ProductStockEntity requireStock(Map<UUID, ProductStockEntity> stocks, UUID productId) {
        ProductStockEntity stock = stocks.get(productId);
        if (stock == null) {
            throw new StockNotInitializedException(productId);
        }
        return stock;
    }

    private void validateSku(String sku) {
        if (sku == null || !SKU_PATTERN.matcher(sku).matches()) {
            throw new InvalidProductException(
                    "sku must match ^[A-Z0-9][A-Z0-9_-]{1,63}$"
            );
        }
    }

    private void validateDetails(String name, String description, BigDecimal unitPrice, String currency) {
        if (name == null || name.isBlank() || name.length() > 255) {
            throw new InvalidProductException("name must not be blank and must be at most 255 characters");
        }
        if (description != null && description.length() > 2000) {
            throw new InvalidProductException("description must be at most 2000 characters");
        }
        if (unitPrice == null || unitPrice.signum() <= 0
                || unitPrice.scale() > 2 || unitPrice.compareTo(MAX_PRICE) > 0) {
            throw new InvalidProductException(
                    "unitPrice must be positive with at most 2 decimal places"
            );
        }
        if (currency == null || !CURRENCY_PATTERN.matcher(currency).matches()) {
            throw new InvalidProductException("currency must be a three-letter uppercase code");
        }
    }

    private int validateQuantity(Integer quantity, String field) {
        int value = quantity == null ? 0 : quantity;
        if (value < 0 || value > MAX_QUANTITY) {
            throw new InvalidProductException(field + " must be between 0 and " + MAX_QUANTITY);
        }
        return value;
    }

    private void validateLowStockThreshold(Integer threshold) {
        if (threshold != null && (threshold < 0 || threshold > MAX_QUANTITY)) {
            throw new InvalidProductException(
                    "lowStockThreshold must be between 0 and " + MAX_QUANTITY
            );
        }
    }

    private ProductResult toResult(ProductEntity entity, ProductStockEntity stock) {
        return new ProductResult(
                entity.getId(),
                entity.getSku(),
                entity.getSellerId(),
                entity.getName(),
                entity.getDescription(),
                entity.getUnitPrice(),
                entity.getCurrency(),
                entity.isActive(),
                stock.available(),
                stock.getLowStockThreshold(),
                stock.isLowStock(),
                stock.getStockVersion(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
