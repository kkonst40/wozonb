package com.example.seller.api;

import com.example.seller.api.dto.AuthStateRequest;
import com.example.seller.api.dto.AuthenticateSellerRequest;
import com.example.seller.api.dto.ChangePasswordRequest;
import com.example.seller.api.dto.CreateAuthSessionRequest;
import com.example.seller.api.dto.CreateSellerRequest;
import com.example.seller.api.dto.RevokeAuthSessionRequest;
import com.example.seller.api.dto.RotateAuthSessionRequest;
import com.example.seller.api.dto.SellerAuthResponse;
import com.example.seller.api.dto.SellerPageResponse;
import com.example.seller.api.dto.SellerResponse;
import com.example.seller.api.dto.UpdateSellerRequest;
import com.example.seller.application.AuthStateCommand;
import com.example.seller.application.AuthenticateSellerCommand;
import com.example.seller.application.ChangePasswordCommand;
import com.example.seller.application.CreateAuthSessionCommand;
import com.example.seller.application.CreateSellerCommand;
import com.example.seller.application.RevokeAuthSessionCommand;
import com.example.seller.application.RotateAuthSessionCommand;
import com.example.seller.application.SellerAuthResult;
import com.example.seller.application.SellerPageResult;
import com.example.seller.application.SellerResult;
import com.example.seller.application.UpdateSellerCommand;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SellerMapperTest {

    private final SellerMapper mapper = new SellerMapper();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void mapsSellerResultMatchingContractFixture() throws Exception {
        UUID sellerId = UUID.fromString("77777777-7777-4777-8777-777777777777");
        Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
        SellerResult result = new SellerResult(
                sellerId,
                "Demo Seller 7777",
                "seller-77777777-7777-4777-8777-777777777777@example.com",
                createdAt,
                createdAt
        );

        SellerResponse response = mapper.toResponse(result);

        assertEquals(sellerId, response.sellerId());
        assertEquals("Demo Seller 7777", response.name());
        assertEquals("seller-77777777-7777-4777-8777-777777777777@example.com", response.email());
        assertEquals(createdAt, response.createdAt());
        assertEquals(createdAt, response.updatedAt());

        JsonNode actual = jsonMapper.readTree(jsonMapper.writeValueAsString(response));
        try (InputStream stream = getClass().getResourceAsStream("/contracts/seller-response.json")) {
            JsonNode expected = jsonMapper.readTree(stream);
            assertEquals(expected, actual);
        }
        assertFalse(actual.has("passwordHash"));
        assertFalse(actual.has("authVersion"));
    }

    @Test
    void mapsDistinctCreatedAndUpdatedTimestamps() {
        UUID sellerId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-02-03T04:05:06Z");
        Instant updatedAt = Instant.parse("2026-03-04T05:06:07Z");
        SellerResult result = new SellerResult(
                sellerId,
                "Shop",
                "shop@example.com",
                createdAt,
                updatedAt
        );

        SellerResponse response = mapper.toResponse(result);

        assertEquals(sellerId, response.sellerId());
        assertEquals("Shop", response.name());
        assertEquals("shop@example.com", response.email());
        assertEquals(createdAt, response.createdAt());
        assertEquals(updatedAt, response.updatedAt());
    }

    @Test
    void mapsCreateRequestToCommandIncludingPassword() {
        CreateSellerCommand command = mapper.toCommand(
                new CreateSellerRequest("Alice Shop", "alice@example.com", "secret123")
        );

        assertEquals(
                new CreateSellerCommand("Alice Shop", "alice@example.com", "secret123"),
                command
        );
    }

    @Test
    void mapsUpdateRequestToCommand() {
        UpdateSellerCommand command = mapper.toCommand(
                new UpdateSellerRequest("Updated Shop", "updated@example.com")
        );

        assertEquals(
                new UpdateSellerCommand("Updated Shop", "updated@example.com"),
                command
        );
    }

    @Test
    void mapsAuthRequestsToCommands() {
        assertEquals(
                new AuthenticateSellerCommand("a@example.com", "secret123"),
                mapper.toCommand(new AuthenticateSellerRequest("a@example.com", "secret123"))
        );
        assertEquals(
                new ChangePasswordCommand("old-pass", "new-pass"),
                mapper.toCommand(new ChangePasswordRequest("old-pass", "new-pass"))
        );

        UUID sellerId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        UUID newTokenId = UUID.randomUUID();
        Instant expiresAt = Instant.parse("2026-12-21T13:00:00Z");
        assertEquals(
                new CreateAuthSessionCommand(sellerId, sessionId, tokenId, 2L, expiresAt),
                mapper.toCommand(new CreateAuthSessionRequest(
                        sellerId,
                        sessionId,
                        tokenId,
                        2L,
                        expiresAt
                ))
        );
        assertEquals(
                new RotateAuthSessionCommand(
                        sellerId,
                        sessionId,
                        tokenId,
                        newTokenId,
                        2L,
                        expiresAt
                ),
                mapper.toCommand(new RotateAuthSessionRequest(
                        sellerId,
                        sessionId,
                        tokenId,
                        newTokenId,
                        2L,
                        expiresAt
                ))
        );
        assertEquals(
                new RevokeAuthSessionCommand(sellerId, sessionId),
                mapper.toCommand(new RevokeAuthSessionRequest(sellerId, sessionId))
        );
        assertEquals(
                new AuthStateCommand(sellerId, sessionId, 2L),
                mapper.toCommand(new AuthStateRequest(sellerId, sessionId, 2L))
        );
    }

    @Test
    void mapsAuthResultExposingAuthVersionButNoPasswordHash() throws Exception {
        UUID sellerId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
        Instant updatedAt = Instant.parse("2026-01-02T00:00:00Z");
        SellerAuthResult result = new SellerAuthResult(
                sellerId,
                "Demo Shop",
                "demo@example.com",
                createdAt,
                updatedAt,
                3L
        );

        SellerAuthResponse response = mapper.toAuthResponse(result);
        JsonNode json = jsonMapper.readTree(jsonMapper.writeValueAsString(response));

        assertEquals(sellerId, response.sellerId());
        assertEquals("Demo Shop", response.name());
        assertEquals("demo@example.com", response.email());
        assertEquals(createdAt, response.createdAt());
        assertEquals(updatedAt, response.updatedAt());
        assertEquals(3L, response.authVersion());
        assertEquals(3L, json.get("authVersion").asLong());
        assertFalse(json.has("passwordHash"));
        assertFalse(json.has("password"));
    }

    @Test
    void mapsPageResultWithItemsAndMetadata() {
        UUID firstId = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
        UUID secondId = UUID.fromString("99999999-9999-4999-8999-999999999999");
        Instant createdAt = Instant.parse("2026-01-04T00:00:00Z");
        Instant updatedAt = Instant.parse("2026-01-05T00:00:00Z");
        SellerPageResult pageResult = new SellerPageResult(
                List.of(
                        new SellerResult(firstId, "First", "first@example.com", createdAt, updatedAt),
                        new SellerResult(secondId, "Second", "second@example.com", createdAt, createdAt)
                ),
                2,
                10,
                25,
                3
        );

        SellerPageResponse response = mapper.toResponse(pageResult);

        assertEquals(2, response.page());
        assertEquals(10, response.size());
        assertEquals(25, response.totalElements());
        assertEquals(3, response.totalPages());
        assertEquals(2, response.items().size());
        SellerResponse first = response.items().get(0);
        assertEquals(firstId, first.sellerId());
        assertEquals("First", first.name());
        assertEquals("first@example.com", first.email());
        assertEquals(createdAt, first.createdAt());
        assertEquals(updatedAt, first.updatedAt());
        SellerResponse second = response.items().get(1);
        assertEquals(secondId, second.sellerId());
        assertEquals("Second", second.name());
        assertEquals("second@example.com", second.email());
        assertEquals(createdAt, second.createdAt());
        assertEquals(createdAt, second.updatedAt());
    }

    @Test
    void mapsEmptyPageResult() {
        SellerPageResponse response = mapper.toResponse(
                new SellerPageResult(List.of(), 0, 20, 0, 0)
        );

        assertTrue(response.items().isEmpty());
        assertEquals(0, response.page());
        assertEquals(20, response.size());
        assertEquals(0, response.totalElements());
        assertEquals(0, response.totalPages());
    }
}
