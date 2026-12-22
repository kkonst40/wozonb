package com.example.product.application;

import com.example.product.domain.ProductStockEntity;
import com.example.product.domain.StockAdjustmentEntity;
import com.example.product.domain.StockAdjustmentType;
import com.example.product.domain.StockMovementEntity;
import com.example.product.domain.StockMovementType;
import com.example.product.repository.ProductRepository;
import com.example.product.repository.ProductStockRepository;
import com.example.product.repository.StockAdjustmentRepository;
import com.example.product.repository.StockMovementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class StockAdminService {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 255;
    private static final int MAX_REASON_LENGTH = 500;

    private final ProductRepository productRepository;
    private final ProductStockRepository productStockRepository;
    private final StockMovementRepository stockMovementRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;

    public StockAdminService(
            ProductRepository productRepository,
            ProductStockRepository productStockRepository,
            StockMovementRepository stockMovementRepository,
            StockAdjustmentRepository stockAdjustmentRepository
    ) {
        this.productRepository = productRepository;
        this.productStockRepository = productStockRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.stockAdjustmentRepository = stockAdjustmentRepository;
    }

    @Transactional(readOnly = true)
    public StockResult get(UUID productId) {
        requireProduct(productId);
        return StockResult.from(findStock(productId));
    }

    @Transactional
    public StockResult set(UUID productId, SetStockCommand command) {
        requireProduct(productId);
        validateQuantity(command.onHand());
        validateReason(command.reason());
        if (command.stockVersion() < 0) {
            throw new InvalidStockOperationException("stockVersion must not be negative");
        }

        Instant now = Instant.now();
        ProductStockEntity stock = lockStock(productId);
        if (stock.getStockVersion() != command.stockVersion()) {
            throw new StockVersionConflictException(productId, stock.getStockVersion());
        }
        if (command.onHand() < stock.getReservedQuantity()) {
            throw new StockBelowReservedException(
                    productId,
                    command.onHand(),
                    stock.getReservedQuantity()
            );
        }

        int previousOnHand = stock.getOnHandQuantity();
        int delta = command.onHand() - previousOnHand;
        if (delta != 0) {
            stock.setOnHand(command.onHand(), now);
            productStockRepository.save(stock);
            stockMovementRepository.save(new StockMovementEntity(
                    UUID.randomUUID(),
                    productId,
                    null,
                    StockMovementType.SET,
                    delta,
                    0,
                    stock.getOnHandQuantity(),
                    stock.getReservedQuantity(),
                    stock.getStockVersion(),
                    command.reason(),
                    null,
                    now
            ));
        }
        return StockResult.from(stock);
    }

    @Transactional
    public StockResult adjust(UUID productId, String idempotencyKey, AdjustStockCommand command) {
        requireProduct(productId);
        validateIdempotencyKey(idempotencyKey);
        validateAdjustment(command);
        String requestHash = hash(productId, command);

        Instant now = Instant.now();
        int inserted = stockAdjustmentRepository.insertIfAbsent(
                idempotencyKey,
                productId,
                requestHash,
                command.delta(),
                command.type().name(),
                command.reason(),
                now
        );
        if (inserted == 0) {
            return replayAdjustment(idempotencyKey, requestHash);
        }

        ProductStockEntity stock = lockStock(productId);
        long result = (long) stock.getOnHandQuantity() + command.delta();
        if (result < 0 || result > ProductService.MAX_QUANTITY) {
            throw new InvalidStockOperationException(
                    "resulting on-hand quantity must be between 0 and "
                            + ProductService.MAX_QUANTITY
            );
        }
        if (result < stock.getReservedQuantity()) {
            throw new StockBelowReservedException(
                    productId,
                    (int) result,
                    stock.getReservedQuantity()
            );
        }

        stock.adjust(command.delta(), now);
        productStockRepository.save(stock);
        stockMovementRepository.save(new StockMovementEntity(
                UUID.randomUUID(),
                productId,
                null,
                StockMovementType.ADJUSTMENT,
                command.delta(),
                0,
                stock.getOnHandQuantity(),
                stock.getReservedQuantity(),
                stock.getStockVersion(),
                command.reason(),
                idempotencyKey,
                now
        ));

        StockAdjustmentEntity adjustment = stockAdjustmentRepository.findById(idempotencyKey)
                .orElseThrow(() -> new StockInconsistencyException(
                        "Stock adjustment disappeared: " + idempotencyKey
                ));
        adjustment.recordResult(
                stock.getOnHandQuantity(),
                stock.getReservedQuantity(),
                stock.getLowStockThreshold(),
                stock.getStockVersion()
        );
        stockAdjustmentRepository.save(adjustment);
        return StockResult.from(stock);
    }

    private StockResult replayAdjustment(String idempotencyKey, String requestHash) {
        StockAdjustmentEntity adjustment = stockAdjustmentRepository.findById(idempotencyKey)
                .orElseThrow(() -> new StockInconsistencyException(
                        "Stock adjustment disappeared: " + idempotencyKey
                ));
        if (!adjustment.getRequestHash().equals(requestHash)) {
            throw new StockIdempotencyConflictException(idempotencyKey);
        }
        if (adjustment.getResultOnHand() == null
                || adjustment.getResultReserved() == null
                || adjustment.getResultStockVersion() == null) {
            throw new StockInconsistencyException(
                    "Stock adjustment has no stored result: " + idempotencyKey
            );
        }
        int available = adjustment.getResultOnHand() - adjustment.getResultReserved();
        Integer threshold = adjustment.getResultLowStockThreshold();
        return new StockResult(
                adjustment.getProductId(),
                adjustment.getResultOnHand(),
                adjustment.getResultReserved(),
                available,
                threshold,
                threshold != null && available <= threshold,
                adjustment.getResultStockVersion(),
                adjustment.getCreatedAt()
        );
    }

    private ProductStockEntity lockStock(UUID productId) {
        return productStockRepository.lockByProductId(productId)
                .orElseThrow(() -> new StockNotInitializedException(productId));
    }

    private ProductStockEntity findStock(UUID productId) {
        return productStockRepository.findById(productId)
                .orElseThrow(() -> new StockNotInitializedException(productId));
    }

    private void requireProduct(UUID productId) {
        if (!productRepository.existsById(productId)) {
            throw new ProductNotFoundException(productId);
        }
    }

    private void validateAdjustment(AdjustStockCommand command) {
        if (command.type() == null) {
            throw new InvalidStockOperationException("adjustment type is required");
        }
        if (command.delta() == 0) {
            throw new InvalidStockOperationException("delta must not be zero");
        }
        if (Math.abs((long) command.delta()) > ProductService.MAX_QUANTITY) {
            throw new InvalidStockOperationException(
                    "delta must be between -" + ProductService.MAX_QUANTITY
                            + " and " + ProductService.MAX_QUANTITY
            );
        }
        validateReason(command.reason());
        if (command.type() == StockAdjustmentType.DAMAGE && command.delta() > 0) {
            throw new InvalidStockOperationException("DAMAGE adjustment must have a negative delta");
        }
        if ((command.type() == StockAdjustmentType.RESTOCK
                || command.type() == StockAdjustmentType.RETURN)
                && command.delta() < 0) {
            throw new InvalidStockOperationException(
                    command.type() + " adjustment must have a positive delta"
            );
        }
    }

    private void validateQuantity(int quantity) {
        if (quantity < 0 || quantity > ProductService.MAX_QUANTITY) {
            throw new InvalidStockOperationException(
                    "onHand must be between 0 and " + ProductService.MAX_QUANTITY
            );
        }
    }

    private void validateReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > MAX_REASON_LENGTH) {
            throw new InvalidStockOperationException(
                    "reason must not be blank and must be at most " + MAX_REASON_LENGTH + " characters"
            );
        }
    }

    private void validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidIdempotencyKeyException("Idempotency-Key header is required");
        }
        if (idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new InvalidIdempotencyKeyException(
                    "Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters"
            );
        }
    }

    private String hash(UUID productId, AdjustStockCommand command) {
        String value = productId + "|" + command.delta() + "|" + command.type() + "|" + command.reason();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
