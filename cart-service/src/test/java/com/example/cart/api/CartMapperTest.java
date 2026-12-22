package com.example.cart.api;

import com.example.cart.api.dto.AddCartItemRequest;
import com.example.cart.api.dto.CartResponse;
import com.example.cart.api.dto.MergeCartItemRequest;
import com.example.cart.api.dto.MergeCartRequest;
import com.example.cart.api.dto.SetCartItemRequest;
import com.example.cart.application.AddCartItemCommand;
import com.example.cart.application.CartItemResult;
import com.example.cart.application.CartResult;
import com.example.cart.application.MergeCartCommand;
import com.example.cart.application.SetCartItemCommand;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CartMapperTest {

    private final CartMapper mapper = new CartMapper();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void mapsCartResultMatchingContractFixture() throws Exception {
        UUID customerId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID productId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        CartResult result = new CartResult(
                customerId,
                "USD",
                List.of(new CartItemResult(productId, 2, now, now)),
                2,
                now
        );

        CartResponse response = mapper.toResponse(result);

        assertEquals(customerId, response.customerId());
        assertEquals("USD", response.currency());
        assertEquals(2, response.totalQuantity());
        assertEquals(1, response.items().size());
        assertEquals(productId, response.items().getFirst().productId());
        assertEquals(2, response.items().getFirst().quantity());
        assertEquals(now, response.updatedAt());
        assertEquals(now, response.items().getFirst().addedAt());
        assertEquals(now, response.items().getFirst().updatedAt());

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(response));
        try (InputStream stream = getClass().getResourceAsStream("/contracts/cart-response.json")) {
            JsonNode expected = jsonMapper.readTree(stream);
            assertEquals(expected, actual);
        }
    }

    @Test
    void mapsCanonicalEmptyCartMatchingContractFixture() throws Exception {
        UUID customerId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        CartResult result = new CartResult(customerId, null, List.of(), 0, null);

        CartResponse response = mapper.toResponse(result);

        assertEquals(customerId, response.customerId());
        assertNull(response.currency());
        assertEquals(0, response.totalQuantity());
        assertEquals(0, response.items().size());
        assertNull(response.updatedAt());

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(response));
        try (InputStream stream = getClass().getResourceAsStream(
                "/contracts/cart-empty-response.json")) {
            JsonNode expected = jsonMapper.readTree(stream);
            assertEquals(expected, actual);
        }
    }

    @Test
    void mapsRequestsToCommands() {
        UUID productId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID secondProductId = UUID.fromString("55555555-5555-5555-5555-555555555555");

        assertEquals(
                new AddCartItemCommand(productId, 2, "USD"),
                mapper.toCommand(new AddCartItemRequest(productId, 2, "USD"))
        );
        assertEquals(
                new SetCartItemCommand(5, "EUR"),
                mapper.toCommand(new SetCartItemRequest(5, "EUR"))
        );
        assertEquals(
                new MergeCartCommand("USD", List.of(
                        new MergeCartCommand.MergeCartItemCommand(productId, 2),
                        new MergeCartCommand.MergeCartItemCommand(secondProductId, 7)
                )),
                mapper.toCommand(new MergeCartRequest("USD", List.of(
                        new MergeCartItemRequest(productId, 2),
                        new MergeCartItemRequest(secondProductId, 7)
                )))
        );
    }
}
