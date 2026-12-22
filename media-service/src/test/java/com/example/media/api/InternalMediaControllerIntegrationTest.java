package com.example.media.api;

import com.example.media.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class InternalMediaControllerIntegrationTest {

    private static final String AUTH = "Bearer local-dev-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @DynamicPropertySource
    static void minioProperties(DynamicPropertyRegistry registry) {
        TestcontainersConfiguration.registerMinio(registry);
    }

    @Test
    void uploadsListsReordersAndDeletesProductImages() throws Exception {
        UUID productId = UUID.randomUUID();
        byte[] png = imageBytes(1200, 600, "png");

        MvcResult firstUpload = mockMvc.perform(multipart("/internal/media")
                        .file(new MockMultipartFile("file", "first.png", "image/png", png))
                        .param("entityType", "PRODUCT")
                        .param("entityId", productId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.primary").value(true))
                .andExpect(jsonPath("$.position").value(0))
                .andExpect(jsonPath("$.variants.MEDIUM.width").value(800))
                .andExpect(jsonPath("$.variants.THUMB.width").value(256))
                .andReturn();
        String firstId = jsonMapper.readTree(firstUpload.getResponse().getContentAsByteArray())
                .get("id").asString();

        MvcResult secondUpload = mockMvc.perform(multipart("/internal/media")
                        .file(new MockMultipartFile("file", "second.png", "image/png", png))
                        .param("entityType", "PRODUCT")
                        .param("entityId", productId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.primary").value(false))
                .andExpect(jsonPath("$.position").value(1))
                .andReturn();
        String secondId = jsonMapper.readTree(secondUpload.getResponse().getContentAsByteArray())
                .get("id").asString();

        mockMvc.perform(get("/internal/media/entity/PRODUCT/{entityId}", productId)
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(firstId))
                .andExpect(jsonPath("$[1].id").value(secondId));

        mockMvc.perform(put("/internal/media/order")
                        .header(HttpHeaders.AUTHORIZATION, AUTH)
                        .contentType("application/json")
                        .content(jsonMapper.writeValueAsString(java.util.Map.of(
                                "entityType", "PRODUCT",
                                "entityId", productId,
                                "mediaIds", java.util.List.of(secondId, firstId)
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(secondId))
                .andExpect(jsonPath("$[0].primary").value(true))
                .andExpect(jsonPath("$[0].position").value(0))
                .andExpect(jsonPath("$[1].id").value(firstId))
                .andExpect(jsonPath("$[1].primary").value(false));

        mockMvc.perform(get("/internal/media/{mediaId}/variants/{variant}", secondId, "thumb")
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("immutable")))
                .andExpect(header().string(HttpHeaders.ETAG, containsString("\"")))
                .andExpect(content().contentType("image/png"));

        mockMvc.perform(delete("/internal/media/{mediaId}", secondId)
                        .param("entityType", "PRODUCT")
                        .param("entityId", productId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/internal/media/entity/PRODUCT/{entityId}", productId)
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(firstId))
                .andExpect(jsonPath("$[0].primary").value(true));
    }

    @Test
    void replacesSingleImageForCustomerAndListsBatch() throws Exception {
        UUID customerId = UUID.randomUUID();
        byte[] png = imageBytes(300, 300, "png");

        MvcResult first = mockMvc.perform(multipart("/internal/media")
                        .file(new MockMultipartFile("file", "avatar-1.png", "image/png", png))
                        .param("entityType", "CUSTOMER")
                        .param("entityId", customerId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isCreated())
                .andReturn();
        String firstId = jsonMapper.readTree(first.getResponse().getContentAsByteArray()).get("id").asString();

        MvcResult second = mockMvc.perform(multipart("/internal/media")
                        .file(new MockMultipartFile("file", "avatar-2.png", "image/png", png))
                        .param("entityType", "CUSTOMER")
                        .param("entityId", customerId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isCreated())
                .andReturn();
        String secondId = jsonMapper.readTree(second.getResponse().getContentAsByteArray()).get("id").asString();
        assertTrue(!firstId.equals(secondId));

        mockMvc.perform(get("/internal/media")
                        .param("entityType", "CUSTOMER")
                        .param("entityIds", customerId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(secondId))
                .andExpect(jsonPath("$[0].primary").value(true));

        mockMvc.perform(delete("/internal/media/entity/CUSTOMER/{entityId}", customerId)
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/internal/media/entity/CUSTOMER/{entityId}", customerId)
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void enforcesInternalTokenAndImageValidation() throws Exception {
        UUID productId = UUID.randomUUID();
        byte[] png = imageBytes(100, 100, "png");
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", png);

        mockMvc.perform(multipart("/internal/media")
                        .file(file)
                        .param("entityType", "PRODUCT")
                        .param("entityId", productId.toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(multipart("/internal/media")
                        .file(new MockMultipartFile("file", "note.txt", "text/plain", "hello".getBytes()))
                        .param("entityType", "PRODUCT")
                        .param("entityId", productId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("unsupported_media_type"));

        mockMvc.perform(multipart("/internal/media")
                        .file(new MockMultipartFile("file", "big.png", "image/png", new byte[5 * 1024 * 1024 + 1]))
                        .param("entityType", "PRODUCT")
                        .param("entityId", productId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("media_too_large"));
    }

    @Test
    void rejectsReorderWithMissingImages() throws Exception {
        UUID productId = UUID.randomUUID();
        byte[] png = imageBytes(200, 100, "png");
        mockMvc.perform(multipart("/internal/media")
                        .file(new MockMultipartFile("file", "one.png", "image/png", png))
                        .param("entityType", "PRODUCT")
                        .param("entityId", productId.toString())
                        .header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/internal/media/order")
                        .header(HttpHeaders.AUTHORIZATION, AUTH)
                        .contentType("application/json")
                        .content("""
                                {"entityType":"PRODUCT","entityId":"%s","mediaIds":["%s"]}
                                """.formatted(productId, UUID.randomUUID())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("media_order_conflict"));
    }

    private byte[] imageBytes(int width, int height, String format) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(30, 110, 200));
            graphics.fillRect(0, 0, width, height);
            graphics.setColor(Color.WHITE);
            graphics.fillRect(width / 5, height / 5, width / 2, height / 2);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
}
