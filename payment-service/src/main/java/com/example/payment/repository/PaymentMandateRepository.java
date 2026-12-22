package com.example.payment.repository;

import com.example.payment.domain.MandateStatus;
import com.example.payment.domain.MandateType;
import com.example.payment.domain.PaymentMandate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PaymentMandateRepository {

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<PaymentMandate> rowMapper = this::map;

    public PaymentMandateRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<PaymentMandate> findActiveByPaymentMethodId(UUID paymentMethodId) {
        return jdbcTemplate.query("""
                SELECT *
                FROM payment_mandates
                WHERE payment_method_id = ? AND status = 'ACTIVE'
                """, rowMapper, paymentMethodId).stream().findFirst();
    }

    public Optional<PaymentMandate> findByPaymentMethodId(UUID paymentMethodId) {
        return jdbcTemplate.query("""
                SELECT *
                FROM payment_mandates
                WHERE payment_method_id = ?
                """, rowMapper, paymentMethodId).stream().findFirst();
    }

    public int activate(UUID mandateId, String providerMandateId, String networkTransactionId) {
        return jdbcTemplate.update("""
                UPDATE payment_mandates
                SET status = 'ACTIVE',
                    provider_mandate_id = ?,
                    initial_network_transaction_id = ?,
                    authentication_status = 'SIMULATED_AUTHENTICATED'
                WHERE id = ? AND status = 'PENDING'
                """, providerMandateId, networkTransactionId, mandateId);
    }

    public int revokePendingByPaymentMethodId(UUID paymentMethodId) {
        return jdbcTemplate.update("""
                UPDATE payment_mandates
                SET status = 'REVOKED', revoked_at = CURRENT_TIMESTAMP
                WHERE payment_method_id = ? AND status = 'PENDING'
                """, paymentMethodId);
    }

    public int revokeByPaymentMethodId(UUID paymentMethodId) {
        return jdbcTemplate.update("""
                UPDATE payment_mandates
                SET status = 'REVOKED',
                    revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP)
                WHERE payment_method_id = ? AND status IN ('ACTIVE', 'PENDING')
                """, paymentMethodId);
    }

    public void insert(PaymentMandate mandate) {
        jdbcTemplate.update("""
                INSERT INTO payment_mandates (
                    id, payment_method_id, provider_mandate_id, type, status,
                    consent_at, consent_ip, consent_user_agent, terms_version,
                    initial_network_transaction_id, authentication_status,
                    max_amount_minor, currency, frequency, next_charge_at,
                    expires_at, revoked_at, created_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                mandate.id(),
                mandate.paymentMethodId(),
                mandate.providerMandateId(),
                mandate.type().name(),
                mandate.status().name(),
                Timestamp.from(mandate.consentAt()),
                mandate.consentIp(),
                mandate.consentUserAgent(),
                mandate.termsVersion(),
                mandate.initialNetworkTransactionId(),
                mandate.authenticationStatus(),
                mandate.maxAmountMinor(),
                mandate.currency(),
                mandate.frequency(),
                toTimestamp(mandate.nextChargeAt()),
                toTimestamp(mandate.expiresAt()),
                toTimestamp(mandate.revokedAt()),
                Timestamp.from(mandate.createdAt())
        );
    }

    private PaymentMandate map(ResultSet resultSet, int rowNumber) throws SQLException {
        return new PaymentMandate(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("payment_method_id", UUID.class),
                resultSet.getString("provider_mandate_id"),
                MandateType.valueOf(resultSet.getString("type")),
                MandateStatus.valueOf(resultSet.getString("status")),
                toInstant(resultSet.getTimestamp("consent_at")),
                resultSet.getString("consent_ip"),
                resultSet.getString("consent_user_agent"),
                resultSet.getString("terms_version"),
                resultSet.getString("initial_network_transaction_id"),
                resultSet.getString("authentication_status"),
                resultSet.getObject("max_amount_minor", Long.class),
                trimNullable(resultSet.getString("currency")),
                resultSet.getString("frequency"),
                toInstant(resultSet.getTimestamp("next_charge_at")),
                toInstant(resultSet.getTimestamp("expires_at")),
                toInstant(resultSet.getTimestamp("revoked_at")),
                toInstant(resultSet.getTimestamp("created_at"))
        );
    }

    private static String trimNullable(String value) {
        return value == null ? null : value.trim();
    }

    private static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
