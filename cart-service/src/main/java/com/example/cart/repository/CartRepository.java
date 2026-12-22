package com.example.cart.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class CartRepository {

    public record CartRow(
            UUID customerId,
            String currency,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record CartItemRow(
            UUID productId,
            int quantity,
            Instant addedAt,
            Instant updatedAt
    ) {
    }

    public record CartSnapshot(
            CartRow cart,
            List<CartItemRow> items
    ) {
    }

    private record CartSnapshotRow(
            CartRow cart,
            CartItemRow item
    ) {
    }

    private final JdbcTemplate jdbcTemplate;

    public CartRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<CartRow> findCart(UUID customerId) {
        return jdbcTemplate.query("""
                SELECT customer_id, currency, created_at, updated_at
                FROM carts
                WHERE customer_id = ?
                """, this::mapCart, customerId).stream().findFirst();
    }

    public Optional<CartRow> findCartForUpdate(UUID customerId) {
        return jdbcTemplate.query("""
                SELECT customer_id, currency, created_at, updated_at
                FROM carts
                WHERE customer_id = ?
                FOR UPDATE
                """, this::mapCart, customerId).stream().findFirst();
    }

    public void insertCartIfAbsent(UUID customerId, String currency) {
        jdbcTemplate.update("""
                INSERT INTO carts (customer_id, currency)
                VALUES (?, ?)
                ON CONFLICT (customer_id) DO NOTHING
                """, customerId, currency);
    }

    public Optional<CartSnapshot> findCartWithItems(UUID customerId) {
        List<CartSnapshotRow> rows = jdbcTemplate.query("""
                SELECT c.customer_id,
                       c.currency,
                       c.created_at AS cart_created_at,
                       c.updated_at AS cart_updated_at,
                       i.product_id,
                       i.quantity,
                       i.added_at AS item_added_at,
                       i.updated_at AS item_updated_at
                FROM carts c
                JOIN cart_items i ON i.customer_id = c.customer_id
                WHERE c.customer_id = ?
                ORDER BY i.added_at ASC, i.product_id ASC
                """, (resultSet, rowNumber) -> new CartSnapshotRow(
                new CartRow(
                        resultSet.getObject("customer_id", UUID.class),
                        trim(resultSet.getString("currency")),
                        toInstant(resultSet.getTimestamp("cart_created_at")),
                        toInstant(resultSet.getTimestamp("cart_updated_at"))
                ),
                new CartItemRow(
                        resultSet.getObject("product_id", UUID.class),
                        resultSet.getInt("quantity"),
                        toInstant(resultSet.getTimestamp("item_added_at")),
                        toInstant(resultSet.getTimestamp("item_updated_at"))
                )
        ), customerId);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        CartRow cart = rows.getFirst().cart();
        List<CartItemRow> items = rows.stream().map(CartSnapshotRow::item).toList();
        return Optional.of(new CartSnapshot(cart, items));
    }

    public List<CartItemRow> findItems(UUID customerId) {
        return jdbcTemplate.query("""
                SELECT product_id, quantity, added_at, updated_at
                FROM cart_items
                WHERE customer_id = ?
                ORDER BY added_at ASC, product_id ASC
                """, this::mapItem, customerId);
    }

    public Optional<CartItemRow> findItem(UUID customerId, UUID productId) {
        return jdbcTemplate.query("""
                SELECT product_id, quantity, added_at, updated_at
                FROM cart_items
                WHERE customer_id = ? AND product_id = ?
                """, this::mapItem, customerId, productId).stream().findFirst();
    }

    public int countItems(UUID customerId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cart_items WHERE customer_id = ?",
                Integer.class,
                customerId
        );
        return count == null ? 0 : count;
    }

    public void insertItem(UUID customerId, UUID productId, int quantity) {
        jdbcTemplate.update("""
                INSERT INTO cart_items (customer_id, product_id, quantity)
                VALUES (?, ?, ?)
                """, customerId, productId, quantity);
    }

    public int updateItemQuantity(UUID customerId, UUID productId, int quantity) {
        return jdbcTemplate.update("""
                UPDATE cart_items
                SET quantity = ?, updated_at = CURRENT_TIMESTAMP
                WHERE customer_id = ? AND product_id = ? AND quantity <> ?
                """, quantity, customerId, productId, quantity);
    }

    public int deleteItem(UUID customerId, UUID productId) {
        return jdbcTemplate.update("""
                DELETE FROM cart_items
                WHERE customer_id = ? AND product_id = ?
                """, customerId, productId);
    }

    public int touchCart(UUID customerId) {
        return jdbcTemplate.update("""
                UPDATE carts
                SET updated_at = CURRENT_TIMESTAMP
                WHERE customer_id = ?
                """, customerId);
    }

    public int deleteCart(UUID customerId) {
        return jdbcTemplate.update("DELETE FROM carts WHERE customer_id = ?", customerId);
    }

    public int deleteExpired(Instant cutoff, int batchSize) {
        Timestamp cutoffTimestamp = Timestamp.from(cutoff);
        return jdbcTemplate.update("""
                WITH expired AS (
                    SELECT customer_id
                    FROM carts
                    WHERE updated_at < ?
                    ORDER BY updated_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                DELETE FROM carts c
                USING expired e
                WHERE c.customer_id = e.customer_id
                  AND c.updated_at < ?
                """, cutoffTimestamp, batchSize, cutoffTimestamp);
    }

    private CartRow mapCart(ResultSet resultSet, int rowNumber) throws SQLException {
        return new CartRow(
                resultSet.getObject("customer_id", UUID.class),
                trim(resultSet.getString("currency")),
                toInstant(resultSet.getTimestamp("created_at")),
                toInstant(resultSet.getTimestamp("updated_at"))
        );
    }

    private CartItemRow mapItem(ResultSet resultSet, int rowNumber) throws SQLException {
        return new CartItemRow(
                resultSet.getObject("product_id", UUID.class),
                resultSet.getInt("quantity"),
                toInstant(resultSet.getTimestamp("added_at")),
                toInstant(resultSet.getTimestamp("updated_at"))
        );
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
