package com.example.order.catalog;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpProductCatalogTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsLookupRequestAndParsesProducts() throws IOException {
        UUID productId = UUID.randomUUID();
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        String baseUrl = startServer(exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, """
                    {"items":[{"id":"%s","sku":"COFFEE","name":"Coffee","unitPrice":21.25,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}]}
                    """.formatted(productId));
        });

        List<CatalogProduct> products = catalog(baseUrl).findByIds(List.of(productId));

        assertEquals(1, products.size());
        assertEquals(productId, products.getFirst().id());
        assertEquals("Coffee", products.getFirst().name());
        assertEquals("USD", products.getFirst().currency());
        assertTrue(products.getFirst().active());
        assertEquals(
                UUID.fromString("77777777-7777-4777-8777-777777777777"),
                products.getFirst().sellerId()
        );
        assertEquals("POST", method.get());
        assertEquals("/api/products/lookup", path.get());
        assertTrue(requestBody.get().contains(productId.toString()));
    }

    @Test
    void returnsOnlyFoundProducts() throws IOException {
        UUID foundId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"items":[{"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}]}
                """.formatted(foundId)));

        List<CatalogProduct> products = catalog(baseUrl).findByIds(List.of(foundId, missingId));

        assertEquals(1, products.size());
        assertEquals(foundId, products.getFirst().id());
    }

    @Test
    void treatsServiceUnavailableAsTransient() throws IOException {
        String baseUrl = startServer(exchange -> respond(
                exchange,
                503,
                """
                        {"code":"internal_error","detail":"try later"}
                        """
        ));

        assertThrows(
                ProductCatalogUnavailableException.class,
                () -> catalog(baseUrl).findByIds(List.of(UUID.randomUUID()))
        );
    }

    @Test
    void treatsTooManyRequestsAsTransient() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 429, "{}"));

        assertThrows(
                ProductCatalogUnavailableException.class,
                () -> catalog(baseUrl).findByIds(List.of(UUID.randomUUID()))
        );
    }

    @Test
    void treatsBadRequestAsContractError() throws IOException {
        String baseUrl = startServer(exchange -> respond(
                exchange,
                400,
                """
                        {"code":"validation_error","detail":"productIds must not be empty"}
                        """
        ));

        assertThrows(
                ProductCatalogContractException.class,
                () -> catalog(baseUrl).findByIds(List.of(UUID.randomUUID()))
        );
    }

    @Test
    void rejectsInvalidJson() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 200, "not-json"));

        assertThrows(
                ProductCatalogContractException.class,
                () -> catalog(baseUrl).findByIds(List.of(UUID.randomUUID()))
        );
    }

    @Test
    void rejectsUnexpectedProductId() throws IOException {
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"items":[{"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}]}
                """.formatted(UUID.randomUUID())));

        assertThrows(
                ProductCatalogContractException.class,
                () -> catalog(baseUrl).findByIds(List.of(UUID.randomUUID()))
        );
    }

    @Test
    void rejectsDuplicateProductId() throws IOException {
        UUID productId = UUID.randomUUID();
        String baseUrl = startServer(exchange -> respond(exchange, 200, """
                {"items":[
                  {"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"},
                  {"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}
                ]}
                """.formatted(productId, productId)));

        assertThrows(
                ProductCatalogContractException.class,
                () -> catalog(baseUrl).findByIds(List.of(productId))
        );
    }

    @Test
    void rejectsInvalidProductFields() throws IOException {
        UUID productId = UUID.randomUUID();
        String[] items = {
                """
                {"id":"%s","name":" ","unitPrice":21.25,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}
                """.formatted(productId),
                """
                {"id":"%s","name":"Coffee","unitPrice":0,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}
                """.formatted(productId),
                """
                {"id":"%s","name":"Coffee","unitPrice":21.255,"currency":"USD","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}
                """.formatted(productId),
                """
                {"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"usd","active":true,"sellerId":"77777777-7777-4777-8777-777777777777"}
                """.formatted(productId),
                """
                {"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"USD","sellerId":"77777777-7777-4777-8777-777777777777"}
                """.formatted(productId)
        };

        for (String item : items) {
            String baseUrl = startServer(exchange -> respond(exchange, 200, "{\"items\":[" + item + "]}"));
            assertThrows(
                    ProductCatalogContractException.class,
                    () -> catalog(baseUrl).findByIds(List.of(productId)),
                    "Item should be rejected: " + item
            );
            stopServer();
        }
    }

    @Test
    void rejectsMissingOrInvalidSellerId() throws IOException {
        UUID productId = UUID.randomUUID();
        String[] items = {
                """
                {"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"USD","active":true}
                """.formatted(productId),
                """
                {"id":"%s","name":"Coffee","unitPrice":21.25,"currency":"USD","active":true,"sellerId":"not-a-uuid"}
                """.formatted(productId)
        };

        for (String item : items) {
            String baseUrl = startServer(exchange -> respond(
                    exchange,
                    200,
                    "{\"items\":[" + item + "]}"
            ));
            assertThrows(
                    ProductCatalogContractException.class,
                    () -> catalog(baseUrl).findByIds(List.of(productId)),
                    "Item should be rejected: " + item
            );
            stopServer();
        }
    }

    @Test
    void splitsLargeRequestsIntoBatches() throws IOException {
        AtomicInteger requests = new AtomicInteger();
        String baseUrl = startServer(exchange -> {
            requests.incrementAndGet();
            respond(exchange, 200, "{\"items\":[]}");
        });
        List<UUID> productIds = IntStream.range(0, 101)
                .mapToObj(index -> UUID.randomUUID())
                .toList();

        List<CatalogProduct> products = catalog(baseUrl).findByIds(productIds);

        assertTrue(products.isEmpty());
        assertEquals(2, requests.get());
    }

    @Test
    void returnsEmptyForEmptyIdsWithoutHttpCall() {
        HttpProductCatalog catalog = new HttpProductCatalog(
                jsonMapper,
                "http://127.0.0.1:1",
                Duration.ofSeconds(1),
                Duration.ofSeconds(1)
        );

        assertTrue(catalog.findByIds(List.of()).isEmpty());
    }

    @Test
    void rejectsInvalidConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new HttpProductCatalog(
                jsonMapper, " ", Duration.ofSeconds(1), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpProductCatalog(
                jsonMapper, "http://localhost", Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new HttpProductCatalog(
                jsonMapper, "http://localhost", Duration.ofSeconds(1), Duration.ZERO));
    }

    private HttpProductCatalog catalog(String baseUrl) {
        return new HttpProductCatalog(
                jsonMapper,
                baseUrl,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
    }

    private String startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/products/lookup", exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        exchange.getResponseBody().write(payload);
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
