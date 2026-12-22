package com.example.payment.repository;

import com.example.payment.application.PaymentView;
import com.example.payment.domain.PaymentAttempt;
import com.example.payment.domain.PaymentStatus;
import com.example.payment.gateway.PaymentGatewayResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PaymentRepository {

    private final JdbcTemplate jdbcTemplate;

    public PaymentRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void createPending(
            UUID paymentId,
            UUID orderId,
            UUID sourceEventId,
            UUID customerId,
            BigDecimal amount,
            String currency,
            String idempotencyKey,
            UUID paymentMethodId,
            String paymentMethodToken,
            UUID mandateId,
            String initialNetworkTransactionId,
            String storedCredentialReason,
            String initialError,
            Duration chargeWindow
    ) {
        jdbcTemplate.update("""
                INSERT INTO payments (
                    id, order_id, source_event_id, customer_id, amount, currency, status,
                    idempotency_key, payment_method_id, payment_method_token, mandate_id,
                    network_transaction_id, initiator, stored_credential_reason, stored_credential_usage,
                    last_error, charge_deadline_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'MERCHANT', ?, 'SUBSEQUENT', ?,
                        CURRENT_TIMESTAMP + (? * INTERVAL '1 millisecond'))
                """,
                paymentId,
                orderId,
                sourceEventId,
                customerId,
                amount,
                currency,
                PaymentStatus.PENDING.name(),
                idempotencyKey,
                paymentMethodId,
                paymentMethodToken,
                mandateId,
                initialNetworkTransactionId,
                storedCredentialReason,
                initialError,
                chargeWindow.toMillis()
        );
    }

    public int moveExpiredPaymentsToReconciliation(
            int maxAttempts,
            Duration processingLease,
            Duration gatewayAttemptBudget
    ) {
        return jdbcTemplate.update("""
                UPDATE payments
                SET status = 'RECONCILIATION_REQUIRED',
                    processing_started_at = NULL,
                    claim_token = NULL,
                    reconciliation_attempts = 0,
                    next_attempt_at = CURRENT_TIMESTAMP,
                    last_error = COALESCE(last_error, 'Charge retry window or attempt limit reached')
                WHERE (status = ?
                       AND (attempt_count >= ?
                            OR charge_deadline_at <= CURRENT_TIMESTAMP + (? * INTERVAL '1 millisecond')))
                   OR (status = ?
                       AND processing_started_at <= CURRENT_TIMESTAMP - (? * INTERVAL '1 millisecond')
                       AND (attempt_count >= ?
                            OR charge_deadline_at <= CURRENT_TIMESTAMP + (? * INTERVAL '1 millisecond')))
                 """,
                PaymentStatus.PENDING.name(),
                maxAttempts,
                gatewayAttemptBudget.toMillis(),
                PaymentStatus.PROCESSING.name(),
                processingLease.toMillis(),
                maxAttempts,
                gatewayAttemptBudget.toMillis()
        );
    }

    public List<PaymentAttempt> claimDuePayments(
            int maxAttempts,
            Duration processingLease,
            Duration gatewayAttemptBudget,
            int batchSize
    ) {
        return jdbcTemplate.query("""
                WITH candidates AS (
                    SELECT payment.id,
                           (SELECT mandate.provider_mandate_id
                            FROM payment_mandates AS mandate
                            WHERE mandate.id = payment.mandate_id) AS provider_mandate_id
                    FROM payments AS payment
                    WHERE (status = ?
                            AND next_attempt_at <= CURRENT_TIMESTAMP
                            AND attempt_count < ?
                            AND charge_deadline_at > CURRENT_TIMESTAMP + (? * INTERVAL '1 millisecond'))
                       OR (status = ?
                            AND processing_started_at <= CURRENT_TIMESTAMP - (? * INTERVAL '1 millisecond')
                            AND attempt_count < ?
                            AND charge_deadline_at > CURRENT_TIMESTAMP + (? * INTERVAL '1 millisecond'))
                    ORDER BY next_attempt_at, created_at
                    LIMIT ?
                    FOR UPDATE OF payment SKIP LOCKED
                )
                UPDATE payments AS payment
                SET status = ?,
                    attempt_count = payment.attempt_count + 1,
                    processing_started_at = CURRENT_TIMESTAMP,
                    claim_token = gen_random_uuid()
                FROM candidates
                WHERE payment.id = candidates.id
                RETURNING payment.id, payment.order_id, payment.customer_id, payment.amount,
                          payment.currency, payment.idempotency_key, payment.attempt_count,
                           payment.last_error, payment.payment_method_id,
                           payment.payment_method_token, payment.mandate_id,
                           payment.network_transaction_id, payment.stored_credential_reason,
                           candidates.provider_mandate_id,
                           payment.charge_deadline_at, payment.reconciliation_attempts,
                           payment.claim_token
                """,
                this::mapPaymentAttempt,
                PaymentStatus.PENDING.name(),
                maxAttempts,
                gatewayAttemptBudget.toMillis(),
                PaymentStatus.PROCESSING.name(),
                processingLease.toMillis(),
                maxAttempts,
                gatewayAttemptBudget.toMillis(),
                batchSize,
                PaymentStatus.PROCESSING.name()
        );
    }

    public List<PaymentAttempt> claimDueReconciliation(int batchSize, Duration processingLease) {
        return jdbcTemplate.query("""
                WITH candidates AS (
                    SELECT payment.id,
                           (SELECT mandate.provider_mandate_id
                            FROM payment_mandates AS mandate
                            WHERE mandate.id = payment.mandate_id) AS provider_mandate_id
                    FROM payments AS payment
                    WHERE (status = ? AND next_attempt_at <= CURRENT_TIMESTAMP)
                       OR (status = ?
                           AND processing_started_at <= CURRENT_TIMESTAMP - (? * INTERVAL '1 millisecond'))
                    ORDER BY next_attempt_at, created_at
                    LIMIT ?
                    FOR UPDATE OF payment SKIP LOCKED
                )
                UPDATE payments AS payment
                SET status = ?,
                    reconciliation_attempts = payment.reconciliation_attempts + 1,
                    processing_started_at = CURRENT_TIMESTAMP,
                    claim_token = gen_random_uuid()
                FROM candidates
                WHERE payment.id = candidates.id
                RETURNING payment.id, payment.order_id, payment.customer_id, payment.amount,
                          payment.currency, payment.idempotency_key, payment.attempt_count,
                          payment.last_error, payment.payment_method_id,
                          payment.payment_method_token, payment.mandate_id,
                          payment.network_transaction_id, payment.stored_credential_reason,
                          candidates.provider_mandate_id,
                          payment.charge_deadline_at, payment.reconciliation_attempts,
                          payment.claim_token
                """,
                this::mapPaymentAttempt,
                PaymentStatus.RECONCILIATION_REQUIRED.name(),
                PaymentStatus.RECONCILING.name(),
                processingLease.toMillis(),
                batchSize,
                PaymentStatus.RECONCILING.name()
        );
    }

    public Optional<PaymentAttempt> claimManualReconciliation(
            UUID paymentId,
            String operator,
            String note
    ) {
        return jdbcTemplate.query("""
                WITH candidate AS (
                    SELECT payment.id,
                           (SELECT mandate.provider_mandate_id
                            FROM payment_mandates AS mandate
                            WHERE mandate.id = payment.mandate_id) AS provider_mandate_id
                    FROM payments AS payment
                    WHERE payment.id = ?
                      AND payment.status = ?
                    FOR UPDATE OF payment
                )
                UPDATE payments AS payment
                SET status = ?,
                    processing_started_at = CURRENT_TIMESTAMP,
                    claim_token = gen_random_uuid(),
                    manual_retry_count = payment.manual_retry_count + 1,
                    last_manual_retry_at = CURRENT_TIMESTAMP,
                    last_manual_retry_by = ?,
                    manual_resolution_note = ?,
                    last_error = NULL
                FROM candidate
                WHERE payment.id = candidate.id
                RETURNING payment.id, payment.order_id, payment.customer_id, payment.amount,
                          payment.currency, payment.idempotency_key, payment.attempt_count,
                          payment.last_error, payment.payment_method_id,
                          payment.payment_method_token, payment.mandate_id,
                          payment.network_transaction_id, payment.stored_credential_reason,
                          candidate.provider_mandate_id,
                          payment.charge_deadline_at, payment.reconciliation_attempts,
                          payment.claim_token
                """,
                this::mapPaymentAttempt,
                paymentId,
                PaymentStatus.MANUAL_RECONCILIATION_REQUIRED.name(),
                PaymentStatus.RECONCILING.name(),
                operator,
                note
        ).stream().findFirst();
    }

    public Optional<PaymentAttempt> findAttemptById(UUID paymentId) {
        return jdbcTemplate.query("""
                SELECT payment.id, payment.order_id, payment.customer_id, payment.amount,
                       payment.currency, payment.idempotency_key, payment.attempt_count,
                       payment.last_error, payment.payment_method_id,
                       payment.payment_method_token, payment.mandate_id,
                       payment.network_transaction_id, payment.stored_credential_reason,
                       (SELECT mandate.provider_mandate_id
                        FROM payment_mandates AS mandate
                        WHERE mandate.id = payment.mandate_id) AS provider_mandate_id,
                       payment.charge_deadline_at, payment.reconciliation_attempts,
                       payment.claim_token
                FROM payments AS payment
                WHERE payment.id = ?
                """,
                this::mapPaymentAttempt,
                paymentId
        ).stream().findFirst();
    }

    public Optional<PaymentStatus> findStatusById(UUID paymentId) {
        return jdbcTemplate.query(
                "SELECT status FROM payments WHERE id = ?",
                (resultSet, rowNumber) -> PaymentStatus.valueOf(resultSet.getString("status")),
                paymentId
        ).stream().findFirst();
    }

    public Optional<ManualReconciliationEntry> findManualEntry(UUID paymentId) {
        return jdbcTemplate.query("""
                SELECT id, order_id, customer_id, amount, currency, status,
                       attempt_count, reconciliation_attempts, manual_retry_count,
                       manual_reconciliation_since, last_error, created_at
                FROM payments
                WHERE id = ?
                """,
                this::mapManualEntry,
                paymentId
        ).stream().findFirst();
    }

    public List<ManualReconciliationEntry> findManualReconciliationQueue(int limit) {
        return jdbcTemplate.query("""
                SELECT id, order_id, customer_id, amount, currency, status,
                       attempt_count, reconciliation_attempts, manual_retry_count,
                       manual_reconciliation_since, last_error, created_at
                FROM payments
                WHERE status = ?
                ORDER BY manual_reconciliation_since, created_at
                LIMIT ?
                """,
                this::mapManualEntry,
                PaymentStatus.MANUAL_RECONCILIATION_REQUIRED.name(),
                limit
        );
    }

    public long countManualReconciliationPending() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE status = ?",
                Long.class,
                PaymentStatus.MANUAL_RECONCILIATION_REQUIRED.name()
        );
        return count == null ? 0L : count;
    }

    public Optional<Instant> oldestManualReconciliationSince() {
        return jdbcTemplate.query(
                "SELECT MIN(manual_reconciliation_since) FROM payments WHERE status = ?",
                (resultSet, rowNumber) -> {
                    Timestamp timestamp = resultSet.getTimestamp(1);
                    return timestamp == null ? null : timestamp.toInstant();
                },
                PaymentStatus.MANUAL_RECONCILIATION_REQUIRED.name()
        ).stream().filter(value -> value != null).findFirst();
    }

    public long countStuckReconciling(Duration processingLease) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM payments
                WHERE status = ?
                  AND processing_started_at <= CURRENT_TIMESTAMP - (? * INTERVAL '1 millisecond')
                """,
                Long.class,
                PaymentStatus.RECONCILING.name(),
                processingLease.toMillis()
        );
        return count == null ? 0L : count;
    }

    public List<UUID> moveExhaustedReconciliationToManual(int maxAttempts) {
        return jdbcTemplate.query("""
                UPDATE payments
                SET status = ?,
                    manual_reconciliation_since = COALESCE(manual_reconciliation_since, CURRENT_TIMESTAMP),
                    processing_started_at = NULL,
                    claim_token = NULL,
                    next_attempt_at = CURRENT_TIMESTAMP,
                    last_error = COALESCE(last_error, 'Automatic reconciliation attempts exhausted')
                WHERE status = ?
                  AND reconciliation_attempts >= ?
                RETURNING id
                """,
                (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class),
                PaymentStatus.MANUAL_RECONCILIATION_REQUIRED.name(),
                PaymentStatus.RECONCILIATION_REQUIRED.name(),
                maxAttempts
        );
    }

    public boolean hasTimedOutResult(UUID paymentId) {
        Boolean exists = jdbcTemplate.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM payment_result_outbox
                    WHERE payment_id = ? AND event_type = 'PaymentTimedOut'
                )
                """,
                Boolean.class,
                paymentId
        );
        return Boolean.TRUE.equals(exists);
    }

    public Optional<PaymentStatus> deferReconciliationOrManual(
            UUID paymentId,
            Instant nextAttemptAt,
            String error,
            int maxAttempts,
            UUID claimToken
    ) {
        return jdbcTemplate.query("""
                WITH target AS (
                    SELECT id,
                           (manual_reconciliation_since IS NOT NULL
                            OR reconciliation_attempts >= ?) AS manual
                    FROM payments
                    WHERE id = ?
                      AND status = ?
                      AND claim_token IS NOT DISTINCT FROM ?
                )
                UPDATE payments AS payment
                SET status = CASE
                        WHEN target.manual THEN ?
                        ELSE ?
                    END,
                    manual_reconciliation_since = CASE
                        WHEN target.manual THEN COALESCE(payment.manual_reconciliation_since, CURRENT_TIMESTAMP)
                        ELSE payment.manual_reconciliation_since
                    END,
                    next_attempt_at = CASE
                        WHEN target.manual THEN CURRENT_TIMESTAMP
                        ELSE ?
                    END,
                    processing_started_at = NULL,
                    claim_token = NULL,
                    last_error = ?
                FROM target
                WHERE payment.id = target.id
                RETURNING payment.status
                """,
                (resultSet, rowNumber) -> PaymentStatus.valueOf(resultSet.getString("status")),
                maxAttempts,
                paymentId,
                PaymentStatus.RECONCILING.name(),
                claimToken,
                PaymentStatus.MANUAL_RECONCILIATION_REQUIRED.name(),
                PaymentStatus.RECONCILIATION_REQUIRED.name(),
                Timestamp.from(nextAttemptAt),
                error
        ).stream().findFirst();
    }

    public int markManualReconciliationRequired(UUID paymentId, String error, UUID claimToken) {
        return jdbcTemplate.update("""
                UPDATE payments
                SET status = ?,
                    manual_reconciliation_since = COALESCE(manual_reconciliation_since, CURRENT_TIMESTAMP),
                    processing_started_at = NULL,
                    claim_token = NULL,
                    next_attempt_at = CURRENT_TIMESTAMP,
                    last_error = ?
                WHERE id = ?
                  AND status IN (?, ?)
                  AND claim_token IS NOT DISTINCT FROM ?
                """,
                PaymentStatus.MANUAL_RECONCILIATION_REQUIRED.name(),
                error,
                paymentId,
                PaymentStatus.RECONCILIATION_REQUIRED.name(),
                PaymentStatus.RECONCILING.name(),
                claimToken
        );
    }

    public int markCompleted(
            UUID paymentId,
            PaymentStatus status,
            PaymentGatewayResult result,
            UUID claimToken
    ) {
        return jdbcTemplate.update("""
                UPDATE payments
                SET status = ?,
                    gateway_reference = ?,
                    gateway_payment_id = ?,
                    authorization_code = ?,
                    decline_code = ?,
                    network_transaction_id = ?,
                    three_ds_status = ?,
                    card_brand = ?,
                    card_last4 = ?,
                    completed_at = CURRENT_TIMESTAMP,
                    processing_started_at = NULL,
                    claim_token = NULL,
                    manual_reconciliation_since = NULL,
                    last_error = NULL
                WHERE id = ? AND status IN (?, ?)
                  AND claim_token IS NOT DISTINCT FROM ?
                """,
                status.name(),
                result.gatewayReference(),
                result.gatewayPaymentId(),
                result.authorizationCode(),
                result.declineCode(),
                result.networkTransactionId(),
                result.threeDsStatus(),
                result.card() == null ? null : result.card().brand(),
                result.card() == null ? null : result.card().last4(),
                paymentId,
                PaymentStatus.PROCESSING.name(),
                PaymentStatus.RECONCILING.name(),
                claimToken
        );
    }

    public int scheduleRetry(
            UUID paymentId,
            Instant nextAttemptAt,
            String error,
            UUID claimToken
    ) {
        return jdbcTemplate.update("""
                UPDATE payments
                SET status = ?, next_attempt_at = ?, processing_started_at = NULL,
                    claim_token = NULL,
                    last_error = ?, completed_at = NULL
                WHERE id = ? AND status = ?
                  AND claim_token IS NOT DISTINCT FROM ?
                """,
                PaymentStatus.PENDING.name(),
                Timestamp.from(nextAttemptAt),
                error,
                paymentId,
                PaymentStatus.PROCESSING.name(),
                claimToken
        );
    }

    public int requireReconciliation(UUID paymentId, String error, UUID claimToken) {
        return jdbcTemplate.update("""
                UPDATE payments
                SET status = ?, next_attempt_at = CURRENT_TIMESTAMP,
                    processing_started_at = NULL, reconciliation_attempts = 0,
                    claim_token = NULL,
                    last_error = ?, completed_at = NULL
                WHERE id = ? AND status = ?
                  AND claim_token IS NOT DISTINCT FROM ?
                """,
                PaymentStatus.RECONCILIATION_REQUIRED.name(),
                error,
                paymentId,
                PaymentStatus.PROCESSING.name(),
                claimToken
        );
    }

    public int deferReconciliation(UUID paymentId, Instant nextAttemptAt, String error) {
        return jdbcTemplate.update("""
                UPDATE payments
                SET status = ?, next_attempt_at = ?, processing_started_at = NULL,
                    claim_token = NULL,
                    last_error = ?
                WHERE id = ? AND status = ?
                """,
                PaymentStatus.RECONCILIATION_REQUIRED.name(),
                Timestamp.from(nextAttemptAt),
                error,
                paymentId,
                PaymentStatus.RECONCILING.name()
        );
    }

    public int markFailed(UUID paymentId, String error, UUID claimToken) {
        return jdbcTemplate.update("""
                UPDATE payments
                SET status = ?, last_error = ?, completed_at = CURRENT_TIMESTAMP,
                    processing_started_at = NULL,
                    claim_token = NULL,
                    manual_reconciliation_since = NULL
                WHERE id = ? AND status IN (?, ?)
                  AND claim_token IS NOT DISTINCT FROM ?
                """,
                PaymentStatus.FAILED.name(),
                error,
                paymentId,
                PaymentStatus.PROCESSING.name(),
                PaymentStatus.RECONCILING.name(),
                claimToken
        );
    }

    public long countReconciliationPending() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE status IN ('RECONCILIATION_REQUIRED', 'RECONCILING')",
                Long.class
        );
        return count == null ? 0L : count;
    }

    public Optional<PaymentView> findViewByPaymentId(UUID paymentId) {
        return jdbcTemplate.query(
                "SELECT " + PAYMENT_VIEW_COLUMNS + " FROM payments WHERE id = ?",
                this::mapPaymentView,
                paymentId
        ).stream().findFirst();
    }

    public Optional<PaymentView> findViewByOrderId(UUID orderId) {
        return jdbcTemplate.query(
                "SELECT " + PAYMENT_VIEW_COLUMNS + " FROM payments WHERE order_id = ?",
                this::mapPaymentView,
                orderId
        ).stream().findFirst();
    }

    public List<PaymentView> findPaymentViews(
            UUID customerId,
            PaymentStatus status,
            int limit,
            long offset
    ) {
        List<Object> args = new ArrayList<>();
        String where = paymentViewFilter(customerId, status, args);
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(
                "SELECT " + PAYMENT_VIEW_COLUMNS + " FROM payments" + where
                        + " ORDER BY created_at DESC, id ASC LIMIT ? OFFSET ?",
                this::mapPaymentView,
                args.toArray()
        );
    }

    public long countPaymentViews(UUID customerId, PaymentStatus status) {
        List<Object> args = new ArrayList<>();
        String where = paymentViewFilter(customerId, status, args);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments" + where,
                Long.class,
                args.toArray()
        );
        return count == null ? 0L : count;
    }

    private String paymentViewFilter(UUID customerId, PaymentStatus status, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (customerId != null) {
            where.append(" AND customer_id = ?");
            args.add(customerId);
        }
        if (status != null) {
            where.append(" AND status = ?");
            args.add(status.name());
        }
        return where.toString();
    }

    private PaymentAttempt mapPaymentAttempt(ResultSet resultSet, int rowNumber) throws SQLException {
        return new PaymentAttempt(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("order_id", UUID.class),
                resultSet.getObject("customer_id", UUID.class),
                resultSet.getBigDecimal("amount"),
                resultSet.getString("currency").trim(),
                resultSet.getString("idempotency_key"),
                resultSet.getInt("attempt_count"),
                resultSet.getString("last_error"),
                string(resultSet.getObject("payment_method_id", UUID.class)),
                resultSet.getString("payment_method_token"),
                string(resultSet.getObject("mandate_id", UUID.class)),
                resultSet.getString("provider_mandate_id"),
                resultSet.getString("network_transaction_id"),
                resultSet.getString("stored_credential_reason"),
                resultSet.getTimestamp("charge_deadline_at").toInstant(),
                resultSet.getInt("reconciliation_attempts"),
                resultSet.getObject("claim_token", UUID.class)
        );
    }

    private ManualReconciliationEntry mapManualEntry(ResultSet resultSet, int rowNumber)
            throws SQLException {
        Timestamp manualSince = resultSet.getTimestamp("manual_reconciliation_since");
        Timestamp createdAt = resultSet.getTimestamp("created_at");
        return new ManualReconciliationEntry(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("order_id", UUID.class),
                resultSet.getObject("customer_id", UUID.class),
                resultSet.getBigDecimal("amount"),
                resultSet.getString("currency").trim(),
                PaymentStatus.valueOf(resultSet.getString("status")),
                resultSet.getInt("attempt_count"),
                resultSet.getInt("reconciliation_attempts"),
                resultSet.getInt("manual_retry_count"),
                manualSince == null ? null : manualSince.toInstant(),
                resultSet.getString("last_error"),
                createdAt == null ? null : createdAt.toInstant()
        );
    }

    private PaymentView mapPaymentView(ResultSet resultSet, int rowNumber) throws SQLException {
        Timestamp manualSince = resultSet.getTimestamp("manual_reconciliation_since");
        Timestamp completedAt = resultSet.getTimestamp("completed_at");
        Timestamp createdAt = resultSet.getTimestamp("created_at");
        return new PaymentView(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("order_id", UUID.class),
                resultSet.getObject("customer_id", UUID.class),
                resultSet.getString("status"),
                resultSet.getBigDecimal("amount"),
                trim(resultSet.getString("currency")),
                resultSet.getObject("payment_method_id", UUID.class),
                resultSet.getString("card_brand"),
                trimNullable(resultSet.getString("card_last4")),
                resultSet.getString("decline_code"),
                resultSet.getString("last_error"),
                resultSet.getString("gateway_reference"),
                resultSet.getInt("attempt_count"),
                resultSet.getInt("reconciliation_attempts"),
                resultSet.getInt("manual_retry_count"),
                manualSince == null ? null : manualSince.toInstant(),
                createdAt == null ? null : createdAt.toInstant(),
                completedAt == null ? null : completedAt.toInstant()
        );
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static String trimNullable(String value) {
        return value == null ? null : value.trim();
    }

    private static String string(UUID value) {
        return value == null ? null : value.toString();
    }

    private static final String PAYMENT_VIEW_COLUMNS = """
            id, order_id, customer_id, status, amount, currency,
            payment_method_id, card_brand, card_last4, decline_code, last_error,
            gateway_reference, attempt_count, reconciliation_attempts, manual_retry_count,
            manual_reconciliation_since, created_at, completed_at
            """;
}
