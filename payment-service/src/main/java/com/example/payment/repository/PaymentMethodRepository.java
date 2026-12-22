package com.example.payment.repository;

import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.SavedPaymentMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PaymentMethodRepository {

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<SavedPaymentMethod> rowMapper = this::map;

    public PaymentMethodRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<SavedPaymentMethod> findById(UUID id) {
        return jdbcTemplate.query("""
                SELECT *
                FROM payment_methods
                WHERE id = ?
                """, rowMapper, id).stream().findFirst();
    }

    public Optional<SavedPaymentMethod> findByIdAndCustomerId(UUID id, UUID customerId) {
        return jdbcTemplate.query("""
                SELECT *
                FROM payment_methods
                WHERE id = ? AND customer_id = ?
                """, rowMapper, id, customerId).stream().findFirst();
    }

    public void lockCustomer(UUID customerId) {
        long lockKey = customerId.getMostSignificantBits() ^ customerId.getLeastSignificantBits();
        jdbcTemplate.query(
                "SELECT pg_advisory_xact_lock(?)",
                statement -> statement.setLong(1, lockKey),
                resultSet -> null
        );
    }

    public Optional<SavedPaymentMethod> findByProviderPaymentMethodId(String providerPaymentMethodId) {
        return jdbcTemplate.query("""
                SELECT *
                FROM payment_methods
                WHERE provider_payment_method_id = ?
                """, rowMapper, providerPaymentMethodId).stream().findFirst();
    }

    public Optional<SavedPaymentMethod> findByIdempotencyKey(String idempotencyKey) {
        return jdbcTemplate.query("""
                SELECT *
                FROM payment_methods
                WHERE idempotency_key = ?
                """, rowMapper, idempotencyKey).stream().findFirst();
    }

    public List<SavedPaymentMethod> findByCustomerId(UUID customerId) {
        return jdbcTemplate.query("""
                SELECT *
                FROM payment_methods
                WHERE customer_id = ?
                ORDER BY is_default DESC, created_at DESC
                """, rowMapper, customerId);
    }

    public void insert(SavedPaymentMethod method) {
        jdbcTemplate.update("""
                INSERT INTO payment_methods (
                    id, customer_id, provider, provider_customer_id,
                    provider_payment_method_id, token_type, brand, last4,
                    exp_month, exp_year, cardholder_name, billing_country, fingerprint,
                    status, provider_challenge_id, is_default, idempotency_key, created_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                method.id(),
                method.customerId(),
                method.provider(),
                method.providerCustomerId(),
                method.providerPaymentMethodId(),
                method.tokenType(),
                method.brand(),
                method.last4(),
                method.expMonth(),
                method.expYear(),
                method.cardholderName(),
                method.billingCountry(),
                method.fingerprint(),
                method.status().name(),
                method.providerChallengeId(),
                method.defaultMethod(),
                method.idempotencyKey(),
                Timestamp.from(method.createdAt())
        );
    }

    public int activate(UUID id) {
        return jdbcTemplate.update("""
                UPDATE payment_methods
                SET status = 'ACTIVE',
                    provider_challenge_id = NULL
                WHERE id = ? AND status = 'PENDING'
                """, id);
    }

    public int markFailed(UUID id) {
        return jdbcTemplate.update("""
                UPDATE payment_methods
                SET status = 'FAILED',
                    provider_challenge_id = NULL
                WHERE id = ? AND status = 'PENDING'
                """, id);
    }

    public int markLastUsed(UUID id) {
        return jdbcTemplate.update("""
                UPDATE payment_methods
                SET last_used_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, id);
    }

    public int revoke(UUID id, UUID customerId) {
        return jdbcTemplate.update("""
                UPDATE payment_methods
                SET status = 'REVOKED',
                    is_default = FALSE,
                    provider_challenge_id = NULL,
                    revoked_at = CURRENT_TIMESTAMP
                WHERE id = ?
                  AND customer_id = ?
                  AND status IN ('ACTIVE', 'PENDING')
                """, id, customerId);
    }

    public int makeDefault(UUID id, UUID customerId) {
        jdbcTemplate.update("""
                UPDATE payment_methods
                SET is_default = FALSE
                WHERE customer_id = ?
                  AND is_default = TRUE
                  AND id <> ?
                  AND EXISTS (
                      SELECT 1
                      FROM payment_methods target
                      WHERE target.id = ?
                        AND target.customer_id = ?
                        AND target.status = 'ACTIVE'
                  )
                """, customerId, id, id, customerId);
        return jdbcTemplate.update("""
                UPDATE payment_methods
                SET is_default = TRUE
                WHERE id = ? AND customer_id = ? AND status = 'ACTIVE'
                """, id, customerId);
    }

    private SavedPaymentMethod map(ResultSet resultSet, int rowNumber) throws SQLException {
        return new SavedPaymentMethod(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("customer_id", UUID.class),
                resultSet.getString("provider"),
                resultSet.getString("provider_customer_id"),
                resultSet.getString("provider_payment_method_id"),
                resultSet.getString("token_type"),
                resultSet.getString("brand"),
                trim(resultSet.getString("last4")),
                resultSet.getInt("exp_month"),
                resultSet.getInt("exp_year"),
                resultSet.getString("cardholder_name"),
                trimNullable(resultSet.getString("billing_country")),
                resultSet.getString("fingerprint"),
                PaymentMethodStatus.valueOf(resultSet.getString("status")),
                resultSet.getString("provider_challenge_id"),
                resultSet.getString("idempotency_key"),
                resultSet.getBoolean("is_default"),
                toInstant(resultSet.getTimestamp("created_at")),
                toInstant(resultSet.getTimestamp("last_used_at")),
                toInstant(resultSet.getTimestamp("revoked_at"))
        );
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static String trimNullable(String value) {
        return value == null ? null : value.trim();
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
