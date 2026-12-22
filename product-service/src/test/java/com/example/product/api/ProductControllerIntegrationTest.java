package com.example.product.api;

import com.example.product.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ProductControllerIntegrationTest {

    private static final String COFFEE_ID = "44444444-4444-4444-4444-444444444444";
    private static final String TEA_ID = "55555555-5555-5555-5555-555555555555";
    private static final String SELLER_ID = "77777777-7777-4777-8777-777777777777";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void returnsSeededProduct() throws Exception {
        mockMvc.perform(get("/api/products/{productId}", COFFEE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("COFFEE"))
                .andExpect(jsonPath("$.sellerId").value(SELLER_ID))
                .andExpect(jsonPath("$.name").value("Coffee"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.availableQuantity").value(1_000_000))
                .andExpect(jsonPath("$.lowStock").value(false));
    }

    @Test
    void returnsNotFoundForUnknownProduct() throws Exception {
        mockMvc.perform(get("/api/products/{productId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
    }

    @Test
    void looksUpProductsInBatch() throws Exception {
        mockMvc.perform(post("/api/products/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productIds":["%s","%s","%s"]}
                                """.formatted(COFFEE_ID, TEA_ID, UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].availableQuantity").isNumber());
    }

    @Test
    void createsUpdatesAndDeactivatesProduct() throws Exception {
        String sku = "TEST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "%s",
                                  "sellerId": "%s",
                                  "name": "Test product",
                                  "description": "Created by integration test",
                                  "unitPrice": 10.00,
                                  "currency": "USD",
                                  "active": true,
                                  "initialQuantity": 25,
                                  "lowStockThreshold": 5
                                }
                                """.formatted(sku, SELLER_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value(sku))
                .andExpect(jsonPath("$.sellerId").value(SELLER_ID))
                .andExpect(jsonPath("$.availableQuantity").value(25))
                .andExpect(jsonPath("$.lowStock").value(false))
                .andReturn();

        JsonNode created = jsonMapper.readTree(createResult.getResponse().getContentAsString());
        UUID productId = UUID.fromString(created.get("id").asString());
        long version = created.get("version").asLong();
        assertEquals("/api/products/" + productId, createResult.getResponse().getHeader("Location"));

        mockMvc.perform(get("/api/products/{productId}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test product"));

        mockMvc.perform(put("/api/products/{productId}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Updated product",
                                  "description": "Updated by integration test",
                                  "unitPrice": 12.50,
                                  "currency": "USD",
                                  "active": true,
                                  "lowStockThreshold": 30,
                                  "version": %d
                                }
                                """.formatted(version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated product"))
                .andExpect(jsonPath("$.unitPrice").value(12.50))
                .andExpect(jsonPath("$.lowStockThreshold").value(30))
                .andExpect(jsonPath("$.lowStock").value(true));

        mockMvc.perform(delete("/api/products/{productId}", productId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{productId}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(post("/api/products/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productIds":["%s"]}
                                """.formatted(productId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].active").value(false));
    }

    @Test
    void filtersProductsBySeller() throws Exception {
        String sku = "SELLER-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID sellerId = UUID.randomUUID();
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "%s",
                                  "sellerId": "%s",
                                  "name": "Seller product",
                                  "unitPrice": 5.00,
                                  "currency": "USD",
                                  "initialQuantity": 1
                                }
                                """.formatted(sku, sellerId)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/products")
                        .param("sellerId", sellerId.toString())
                        .param("page", "0")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].sellerId").value(sellerId.toString()));
    }

    @Test
    void rejectsDuplicateSku() throws Exception {
        String sku = "DUP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String body = """
                {
                  "sku": "%s",
                  "sellerId": "%s",
                  "name": "Duplicate",
                  "unitPrice": 10.00,
                  "currency": "USD"
                }
                """.formatted(sku, SELLER_ID);

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("duplicate_sku"));
    }

    @Test
    void rejectsInvalidProduct() throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "INVALID",
                                  "sellerId": "%s",
                                  "name": "Invalid",
                                  "unitPrice": 0.00,
                                  "currency": "USD"
                                }
                                """.formatted(SELLER_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void rejectsMissingSellerId() throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "NO-SELLER",
                                  "name": "No seller",
                                  "unitPrice": 1.00,
                                  "currency": "USD"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void rejectsEmptyLookup() throws Exception {
        mockMvc.perform(post("/api/products/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productIds":[]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void returnsNotFoundWhenDeletingUnknownProduct() throws Exception {
        mockMvc.perform(delete("/api/products/{productId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
    }

    @Test
    void rejectsInvalidPageSize() throws Exception {
        mockMvc.perform(get("/api/products").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void filtersProductsByActiveFlag() throws Exception {
        String sku = "FILTER-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "%s",
                                  "sellerId": "%s",
                                  "name": "Filter product",
                                  "unitPrice": 10.00,
                                  "currency": "USD",
                                  "active": true
                                }
                                """.formatted(sku, SELLER_ID)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode created = jsonMapper.readTree(createResult.getResponse().getContentAsString());
        UUID productId = UUID.fromString(created.get("id").asString());

        mockMvc.perform(delete("/api/products/{productId}", productId))
                .andExpect(status().isNoContent());

        MvcResult inactiveResult = mockMvc.perform(get("/api/products")
                        .param("active", "false")
                        .param("page", "0")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(containsProduct(inactiveResult, productId));

        MvcResult activeResult = mockMvc.perform(get("/api/products")
                        .param("active", "true")
                        .param("page", "0")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(containsProduct(activeResult, productId));
    }

    private boolean containsProduct(MvcResult result, UUID productId) throws Exception {
        JsonNode items = jsonMapper.readTree(result.getResponse().getContentAsString()).get("items");
        for (JsonNode item : items) {
            if (productId.toString().equals(item.get("id").asString())) {
                return true;
            }
        }
        return false;
    }

    @Test
    void rejectsStaleVersion() throws Exception {
        String sku = "VER-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "%s",
                                  "sellerId": "%s",
                                  "name": "Versioned",
                                  "unitPrice": 10.00,
                                  "currency": "USD"
                                }
                                """.formatted(sku, SELLER_ID)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode created = jsonMapper.readTree(createResult.getResponse().getContentAsString());
        UUID productId = UUID.fromString(created.get("id").asString());

        mockMvc.perform(put("/api/products/{productId}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Versioned updated",
                                  "unitPrice": 11.00,
                                  "currency": "USD",
                                  "active": true,
                                  "version": 99
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("product_version_conflict"));
    }

    @Test
    void listsProductsWithPagination() throws Exception {
        mockMvc.perform(get("/api/products").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalElements").isNumber());
    }

    @Test
    void searchesProductsByNameOrSkuAndSortsResults() throws Exception {
        UUID sellerId = UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String zetaSku = "ZETA-" + suffix;
        String alphaSku = "ALPHA-" + suffix;
        createProduct(zetaSku, sellerId, "Zeta Widget", "20.00");
        createProduct(alphaSku, sellerId, "Alpha Gadget", "5.00");

        mockMvc.perform(get("/api/products")
                        .param("sellerId", sellerId.toString())
                        .param("q", "widget"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].sku").value(zetaSku))
                .andExpect(jsonPath("$.items[0].name").value("Zeta Widget"));

        mockMvc.perform(get("/api/products")
                        .param("sellerId", sellerId.toString())
                        .param("q", "alpha-" + suffix.toLowerCase()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].sku").value(alphaSku));

        mockMvc.perform(get("/api/products")
                        .param("sellerId", sellerId.toString())
                        .param("sort", "price")
                        .param("direction", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sku").value(alphaSku))
                .andExpect(jsonPath("$.items[1].sku").value(zetaSku));

        mockMvc.perform(get("/api/products")
                        .param("sellerId", sellerId.toString())
                        .param("sort", "name")
                        .param("direction", "desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sku").value(zetaSku))
                .andExpect(jsonPath("$.items[1].sku").value(alphaSku));

        mockMvc.perform(get("/api/products").param("sort", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/api/products").param("direction", "sideways"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void treatsSearchWildcardsLiterallyAndRejectsLongQuery() throws Exception {
        UUID sellerId = UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String percentSku = "PCT-" + suffix;
        String plainSku = "PLN-" + suffix;
        createProduct(percentSku, sellerId, "Cotton 100% " + suffix, "10.00");
        createProduct(plainSku, sellerId, "Cotton 100X " + suffix, "10.00");

        mockMvc.perform(get("/api/products")
                        .param("sellerId", sellerId.toString())
                        .param("q", "100%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].sku").value(percentSku));

        mockMvc.perform(get("/api/products")
                        .param("sellerId", sellerId.toString())
                        .param("q", "100_"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/products").param("q", "x".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void updateCanClearThresholdAndReactivateInactiveProduct() throws Exception {
        String sku = "UPD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        MvcResult createResult = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "%s",
                                  "sellerId": "%s",
                                  "name": "Threshold product",
                                  "unitPrice": 10.00,
                                  "currency": "USD",
                                  "initialQuantity": 2,
                                  "lowStockThreshold": 5
                                }
                                """.formatted(sku, SELLER_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lowStock").value(true))
                .andReturn();
        JsonNode created = jsonMapper.readTree(createResult.getResponse().getContentAsString());
        UUID productId = UUID.fromString(created.get("id").asString());

        MvcResult updateResult = mockMvc.perform(put("/api/products/{productId}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Threshold product",
                                  "description": null,
                                  "unitPrice": 10.00,
                                  "currency": "USD",
                                  "active": false,
                                  "lowStockThreshold": null,
                                  "version": %d
                                }
                                """.formatted(created.get("version").asLong())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andReturn();
        JsonNode updated = jsonMapper.readTree(updateResult.getResponse().getContentAsString());
        assertTrue(
                updated.path("lowStockThreshold").isNull()
                        || updated.path("lowStockThreshold").isMissingNode()
        );
        assertFalse(updated.path("lowStock").asBoolean());

        mockMvc.perform(put("/api/products/{productId}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Threshold product",
                                  "description": null,
                                  "unitPrice": 10.00,
                                  "currency": "USD",
                                  "active": true,
                                  "lowStockThreshold": null,
                                  "version": %d
                                }
                                """.formatted(updated.get("version").asLong())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    private void createProduct(String sku, UUID sellerId, String name, String price) throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "%s",
                                  "sellerId": "%s",
                                  "name": "%s",
                                  "unitPrice": %s,
                                  "currency": "USD",
                                  "initialQuantity": 1
                                }
                                """.formatted(sku, sellerId, name, price)))
                .andExpect(status().isCreated());
    }
}
