package com.example.notification.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class OrderRecipientRepository {

    private final JdbcTemplate jdbcTemplate;

    public OrderRecipientRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsert(UUID orderId, UUID customerId) {
        jdbcTemplate.update("""
                INSERT INTO order_recipients (order_id, customer_id)
                VALUES (?, ?)
                ON CONFLICT (order_id) DO UPDATE
                SET customer_id = EXCLUDED.customer_id,
                    updated_at = CURRENT_TIMESTAMP
                """,
                orderId,
                customerId
        );
    }

    public Optional<UUID> findCustomerId(UUID orderId) {
        return jdbcTemplate.query(
                        "SELECT customer_id FROM order_recipients WHERE order_id = ?",
                        (resultSet, rowNumber) -> resultSet.getObject("customer_id", UUID.class),
                        orderId
                )
                .stream()
                .findFirst();
    }
}
