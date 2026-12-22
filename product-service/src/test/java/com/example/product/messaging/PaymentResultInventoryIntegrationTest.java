package com.example.product.messaging;

import com.example.product.TestcontainersConfiguration;
import com.example.product.application.CreateProductCommand;
import com.example.product.application.InventoryReservationService;
import com.example.product.application.ProductResult;
import com.example.product.application.ProductService;
import com.example.product.application.ReserveStockCommand;
import com.example.product.domain.ProductStockEntity;
import com.example.product.domain.ReservationStatus;
import com.example.product.messaging.contract.PaymentResultEvent;
import com.example.product.repository.ProcessedPaymentEventRepository;
import com.example.product.repository.ProductStockRepository;
import com.example.product.repository.StockReservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.consumer.group-id=product-service-kafka-test",
        "app.inventory.expiry-enabled=false"
})
class PaymentResultInventoryIntegrationTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private InventoryReservationService inventoryReservationService;

    @Autowired
    private ProductStockRepository productStockRepository;

    @Autowired
    private StockReservationRepository stockReservationRepository;

    @Autowired
    private ProcessedPaymentEventRepository processedPaymentEventRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void confirmsReservationOnSucceededAndIgnoresDuplicateEvent() throws Exception {
        TestData data = createReservedProduct(5, 2);
        PaymentResultEvent event = succeededEvent(data.orderId());

        send(event);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertEquals(3, stock(data.productId()).getOnHandQuantity());
            assertEquals(0, stock(data.productId()).getReservedQuantity());
            assertEquals(
                    ReservationStatus.CONFIRMED,
                    stockReservationRepository.findById(data.orderId()).orElseThrow().getStatus()
            );
        });

        send(event);

        await().during(Duration.ofMillis(300)).atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                assertEquals(1, processedPaymentEventRepository.countByOrderId(data.orderId()))
        );
        assertEquals(3, stock(data.productId()).getOnHandQuantity());
    }

    @Test
    void releasesReservationOnDeclinedPayment() throws Exception {
        TestData data = createReservedProduct(5, 2);

        send(declinedEvent(data.orderId()));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertEquals(5, stock(data.productId()).getOnHandQuantity());
            assertEquals(0, stock(data.productId()).getReservedQuantity());
            assertEquals(
                    ReservationStatus.RELEASED,
                    stockReservationRepository.findById(data.orderId()).orElseThrow().getStatus()
            );
        });
    }

    @Test
    void confirmsExpiredReservationWhenStockIsStillAvailable() throws Exception {
        TestData data = createReservedProduct(5, 2);
        jdbcTemplate.update(
                "UPDATE stock_reservations SET expires_at = now() - interval '1 minute' WHERE order_id = ?",
                data.orderId()
        );
        inventoryReservationService.expire(data.orderId());
        assertEquals(
                ReservationStatus.EXPIRED,
                stockReservationRepository.findById(data.orderId()).orElseThrow().getStatus()
        );

        send(succeededEvent(data.orderId()));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertEquals(3, stock(data.productId()).getOnHandQuantity());
            assertEquals(0, stock(data.productId()).getReservedQuantity());
            var reservation = stockReservationRepository.findById(data.orderId()).orElseThrow();
            assertEquals(ReservationStatus.CONFIRMED, reservation.getStatus());
            assertTrue(reservation.isConfirmedLate());
        });
    }

    @Test
    void recordsConflictWhenLateConfirmationCannotBeFulfilled() throws Exception {
        TestData data = createReservedProduct(1, 1);
        jdbcTemplate.update(
                "UPDATE stock_reservations SET expires_at = now() - interval '1 minute' WHERE order_id = ?",
                data.orderId()
        );
        inventoryReservationService.expire(data.orderId());

        UUID secondOrderId = UUID.randomUUID();
        inventoryReservationService.reserve(new ReserveStockCommand(
                secondOrderId,
                List.of(new ReserveStockCommand.ReserveStockItemCommand(data.productId(), 1))
        ));

        send(succeededEvent(data.orderId()));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*) FROM inventory_conflicts
                        WHERE order_id = ? AND reason = 'INSUFFICIENT_STOCK_AFTER_EXPIRY'
                        """,
                        Integer.class,
                        data.orderId()
                )
        ));
        assertEquals(1, stock(data.productId()).getOnHandQuantity());
        assertEquals(1, stock(data.productId()).getReservedQuantity());
    }

    @Test
    void recordsConflictWhenSucceededArrivesAfterRelease() throws Exception {
        TestData data = createReservedProduct(5, 2);
        inventoryReservationService.release(data.orderId());
        assertEquals(
                ReservationStatus.RELEASED,
                stockReservationRepository.findById(data.orderId()).orElseThrow().getStatus()
        );

        PaymentResultEvent event = succeededEvent(data.orderId());
        send(event);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertEquals(
                    1,
                    jdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*) FROM inventory_conflicts
                            WHERE order_id = ? AND reason = 'SUCCEEDED_AFTER_RELEASE'
                            """,
                            Integer.class,
                            data.orderId()
                    )
            );
            assertTrue(processedPaymentEventRepository.existsById(event.eventId()));
        });
        assertEquals(5, stock(data.productId()).getOnHandQuantity());
        assertEquals(0, stock(data.productId()).getReservedQuantity());
    }

    @Test
    void recordsConflictWhenFailedArrivesAfterConfirmation() throws Exception {
        TestData data = createReservedProduct(5, 2);
        inventoryReservationService.confirm(data.orderId());
        assertEquals(
                ReservationStatus.CONFIRMED,
                stockReservationRepository.findById(data.orderId()).orElseThrow().getStatus()
        );

        PaymentResultEvent event = declinedEvent(data.orderId());
        send(event);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertEquals(
                    1,
                    jdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*) FROM inventory_conflicts
                            WHERE order_id = ? AND reason = 'FAILED_AFTER_CONFIRMED'
                            """,
                            Integer.class,
                            data.orderId()
                    )
            );
            assertTrue(processedPaymentEventRepository.existsById(event.eventId()));
        });
        assertEquals(3, stock(data.productId()).getOnHandQuantity());
        assertEquals(0, stock(data.productId()).getReservedQuantity());
    }

    private TestData createReservedProduct(int initialQuantity, int reservedQuantity) {
        String sku = "KAFKA-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ProductResult product = productService.create(new CreateProductCommand(
                sku,
                UUID.randomUUID(),
                "Kafka product",
                null,
                new BigDecimal("21.25"),
                "USD",
                true,
                initialQuantity,
                null
        ));
        UUID orderId = UUID.randomUUID();
        inventoryReservationService.reserve(new ReserveStockCommand(
                orderId,
                List.of(new ReserveStockCommand.ReserveStockItemCommand(
                        product.id(),
                        reservedQuantity
                ))
        ));
        return new TestData(product.id(), orderId);
    }

    private void send(PaymentResultEvent event) throws Exception {
        kafkaTemplate.send(
                "payment-results",
                event.orderId().toString(),
                jsonMapper.writeValueAsString(event)
        ).get();
    }

    private ProductStockEntity stock(UUID productId) {
        return productStockRepository.findById(productId).orElseThrow();
    }

    private PaymentResultEvent succeededEvent(UUID orderId) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                "PaymentSucceeded",
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                "SUCCEEDED",
                new BigDecimal("42.50"),
                "USD",
                "gateway-ref",
                null,
                Instant.now()
        );
    }

    private PaymentResultEvent declinedEvent(UUID orderId) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                "PaymentFailed",
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                "DECLINED",
                new BigDecimal("42.50"),
                "USD",
                null,
                "declined",
                Instant.now()
        );
    }

    private record TestData(UUID productId, UUID orderId) {
    }
}
