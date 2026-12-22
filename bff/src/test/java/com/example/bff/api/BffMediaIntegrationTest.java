package com.example.bff.api;

import com.example.bff.security.JwtTokenService;
import com.example.bff.security.SessionService;
import com.example.bff.support.StubHttpServer;
import com.example.bff.support.StubHttpServer.Response;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BffMediaIntegrationTest {

    private static final StubHttpServer CUSTOMER = StubHttpServer.start();
    private static final StubHttpServer SELLER = StubHttpServer.start();
    private static final StubHttpServer PRODUCT = StubHttpServer.start();
    private static final StubHttpServer MEDIA = StubHttpServer.start();
    private static final UUID SITE_ENTITY_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("app.upstream.customer.base-url", CUSTOMER::baseUrl);
        registry.add("app.upstream.seller.base-url", SELLER::baseUrl);
        registry.add("app.upstream.product.base-url", PRODUCT::baseUrl);
        registry.add("app.upstream.media.base-url", MEDIA::baseUrl);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private SessionService sessionService;

    @BeforeEach
    void resetStubs() {
        CUSTOMER.reset();
        SELLER.reset();
        PRODUCT.reset();
        MEDIA.reset();
        CUSTOMER.handle(request -> Response.ok("{\"active\":true}"));
        SELLER.handle(request -> Response.ok("{\"active\":true}"));
    }

    @AfterAll
    static void stopStubs() {
        CUSTOMER.close();
        SELLER.close();
        PRODUCT.close();
        MEDIA.close();
    }

    @Test
    void uploadsSellerProductImageChecksOwnershipAndServesVariant() throws Exception {
        UUID sellerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID mediaId = UUID.randomUUID();
        String token = sellerToken(sellerId);

        PRODUCT.handle(request -> {
            if (request.method().equals("GET") && request.path().equals("/api/products/" + productId)) {
                return Response.ok(productJson(productId, sellerId));
            }
            return new Response(404, "{\"code\":\"product_not_found\",\"detail\":\"Product not found\"}");
        });
        MEDIA.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /internal/media")) {
                return Response.created(mediaJson(mediaId, "PRODUCT", productId, true, 0));
            }
            if (route.equals("GET /internal/media/" + mediaId + "/variants/medium")) {
                return Response.bytes(
                        200,
                        "media-bytes",
                        "image/png",
                        Map.of("ETag", "\"abc123\"", "Cache-Control", "public, max-age=60")
                );
            }
            return new Response(404, "{\"code\":\"media_not_found\",\"detail\":\"Media not found\"}");
        });

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "coffee.png",
                "image/png",
                new byte[]{1, 2, 3, 4}
        );
        mockMvc.perform(multipart("/api/seller/products/{productId}/images", productId)
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(mediaId.toString()))
                .andExpect(jsonPath("$.primary").value(true))
                .andExpect(jsonPath("$.mediumUrl").value("/api/media/" + mediaId + "/medium"));

        StubHttpServer.Request upload = MEDIA.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().equals("/internal/media"))
                .findFirst()
                .orElseThrow();
        assertTrue(upload.header("authorization").equals("Bearer local-dev-token"));
        assertTrue(upload.header("content-type").startsWith("multipart/form-data; boundary="));
        assertTrue(upload.body().contains("name=\"file\""));
        assertTrue(upload.body().contains("coffee.png"));

        mockMvc.perform(get("/api/media/{id}/{variant}", mediaId, "medium"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"abc123\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("immutable")))
                .andExpect(content().contentType("image/png"))
                .andExpect(content().string("media-bytes"));

        UUID foreignSellerId = UUID.randomUUID();
        PRODUCT.handle(request -> Response.ok(productJson(productId, foreignSellerId)));
        int mediaRequestsBefore = MEDIA.requests().size();
        mockMvc.perform(multipart("/api/seller/products/{productId}/images", productId)
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertTrue(MEDIA.requests().size() == mediaRequestsBefore);

        mockMvc.perform(multipart("/api/seller/products/{productId}/images", productId).file(file))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enrichesCatalogProductsCustomerAvatarAndBanners() throws Exception {
        UUID sellerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID productMediaId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID avatarId = UUID.randomUUID();
        UUID bannerId = UUID.randomUUID();
        String customerToken = customerToken(customerId);

        PRODUCT.handle(request -> {
            if (request.path().equals("/api/products")) {
                return Response.ok("""
                        {"items":[%s],"page":0,"size":20,"totalElements":1,"totalPages":1}
                        """.formatted(productJson(productId, sellerId)));
            }
            return new Response(404, "{\"code\":\"product_not_found\",\"detail\":\"Not found\"}");
        });
        CUSTOMER.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/customers/auth-state")) {
                return Response.ok("{\"active\":true}");
            }
            if (route.equals("GET /v1/customers/" + customerId)) {
                return Response.ok(customerJson(customerId));
            }
            return new Response(404, "{\"code\":\"customer_not_found\",\"detail\":\"Not found\"}");
        });
        MEDIA.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /internal/media")) {
                String entityType = request.query().get("entityType");
                if ("PRODUCT".equals(entityType)) {
                    return Response.ok("[" + mediaJson(productMediaId, "PRODUCT", productId, true, 0) + "]");
                }
                if ("CUSTOMER".equals(entityType)) {
                    return Response.ok("[" + mediaJson(avatarId, "CUSTOMER", customerId, true, 0) + "]");
                }
                return Response.ok("[]");
            }
            if (route.equals("GET /internal/media/entity/SITE_BANNER/" + SITE_ENTITY_ID)) {
                return Response.ok("[" + mediaJson(bannerId, "SITE_BANNER", SITE_ENTITY_ID, true, 0) + "]");
            }
            if (route.equals("GET /internal/media/entity/CUSTOMER/" + customerId)) {
                return Response.ok("[" + mediaJson(avatarId, "CUSTOMER", customerId, true, 0) + "]");
            }
            return new Response(404, "{\"code\":\"media_not_found\",\"detail\":\"Media not found\"}");
        });

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].images.length()").value(1))
                .andExpect(jsonPath("$.items[0].images[0].id").value(productMediaId.toString()))
                .andExpect(jsonPath("$.items[0].images[0].primary").value(true))
                .andExpect(jsonPath("$.items[0].images[0].thumbUrl")
                        .value("/api/media/" + productMediaId + "/thumb"));
        assertTrue(MEDIA.requests().size() > 0, "expected media request for product enrichment");

        mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.avatar.id").value(avatarId.toString()))
                .andExpect(jsonPath("$.avatar.mediumUrl").value("/api/media/" + avatarId + "/medium"));

        mockMvc.perform(get("/api/banners"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(bannerId.toString()));

        mockMvc.perform(get("/api/admin/banners"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/banners")
                        .cookie(new jakarta.servlet.http.Cookie(
                                SessionService.ADMIN_COOKIE,
                                sessionService.adminCookie().getValue()
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(bannerId.toString()));
    }

    private String customerToken(UUID customerId) {
        return jwtTokenService.issue(
                customerId,
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        ).accessToken();
    }

    private String sellerToken(UUID sellerId) {
        return jwtTokenService.issue(
                sellerId,
                "seller",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        ).accessToken();
    }

    private static String productJson(UUID productId, UUID sellerId) {
        return """
                {
                  "id":"%s",
                  "sku":"COFFEE",
                  "sellerId":"%s",
                  "name":"Coffee",
                  "description":"Beans",
                  "unitPrice":21.25,
                  "currency":"USD",
                  "active":true,
                  "availableQuantity":10,
                  "lowStockThreshold":null,
                  "lowStock":false,
                  "stockVersion":1,
                  "version":0,
                  "createdAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(productId, sellerId);
    }

    private static String customerJson(UUID customerId) {
        return """
                {
                  "customerId":"%s",
                  "email":"anna@example.com",
                  "name":"Anna",
                  "createdAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(customerId);
    }

    private static String mediaJson(
            UUID mediaId,
            String entityType,
            UUID entityId,
            boolean primary,
            int position
    ) {
        return """
                {
                  "id":"%s",
                  "entityType":"%s",
                  "entityId":"%s",
                  "position":%d,
                  "primary":%s,
                  "contentType":"image/png",
                  "sizeBytes":1234,
                  "width":1200,
                  "height":600,
                  "checksum":"abc",
                  "originalFilename":"photo.png",
                  "createdAt":"2026-01-01T00:00:00Z",
                  "variants":{
                    "ORIGINAL":{"key":"ORIGINAL","contentType":"image/png","checksum":"a","sizeBytes":1234,"width":1200,"height":600},
                    "THUMB":{"key":"THUMB","contentType":"image/png","checksum":"b","sizeBytes":123,"width":256,"height":128}
                  }
                }
                """.formatted(mediaId, entityType, entityId, position, primary);
    }
}
