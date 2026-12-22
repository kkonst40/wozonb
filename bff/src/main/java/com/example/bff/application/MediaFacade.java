package com.example.bff.application;

import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.upstream.MediaClient;
import com.example.bff.upstream.dto.CustomerDto;
import com.example.bff.upstream.dto.CustomerPageDto;
import com.example.bff.upstream.dto.MediaAssetDto;
import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductPageDto;
import com.example.bff.upstream.dto.SellerDto;
import com.example.bff.upstream.dto.SellerPageDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MediaFacade {

    public static final String ENTITY_PRODUCT = "PRODUCT";
    public static final String ENTITY_SELLER = "SELLER";
    public static final String ENTITY_CUSTOMER = "CUSTOMER";
    public static final String ENTITY_SITE_BANNER = "SITE_BANNER";

    private static final Logger logger = LoggerFactory.getLogger(MediaFacade.class);

    private final MediaClient mediaClient;

    public MediaFacade(MediaClient mediaClient) {
        this.mediaClient = mediaClient;
    }

    public MediaImageDto upload(String entityType, UUID entityId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BffValidationException("Image file is required");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException exception) {
            throw new BffValidationException("Could not read uploaded image");
        }
        MediaAssetDto asset = mediaClient.upload(
                entityType,
                entityId,
                file.getOriginalFilename(),
                content
        );
        return toImage(asset);
    }

    public List<MediaImageDto> listForEntity(String entityType, UUID entityId) {
        return mediaClient.listEntity(entityType, entityId).stream()
                .map(MediaFacade::toImage)
                .toList();
    }

    public List<MediaImageDto> reorder(String entityType, UUID entityId, List<UUID> mediaIds) {
        if (mediaIds == null) {
            throw new BffValidationException("mediaIds is required");
        }
        return mediaClient.reorder(entityType, entityId, mediaIds).stream()
                .map(MediaFacade::toImage)
                .toList();
    }

    public void delete(UUID mediaId, String entityType, UUID entityId) {
        mediaClient.delete(mediaId, entityType, entityId);
    }

    public void deleteEntity(String entityType, UUID entityId) {
        mediaClient.deleteEntity(entityType, entityId);
    }

    public MediaClient.VariantContent content(UUID mediaId, String variant) {
        String normalized = variant == null ? "" : variant.trim().toLowerCase(java.util.Locale.ROOT);
        if (!List.of("original", "large", "medium", "thumb").contains(normalized)) {
            throw new BffValidationException("Unknown media variant: " + variant);
        }
        return mediaClient.getVariant(mediaId, normalized);
    }

    public Map<UUID, List<MediaImageDto>> productImagesBatch(Collection<UUID> productIds) {
        return batchFailOpen(ENTITY_PRODUCT, productIds);
    }

    public ProductDto enrich(ProductDto product) {
        if (product == null) {
            return null;
        }
        List<MediaImageDto> images = listFailOpen(ENTITY_PRODUCT, product.id());
        return withImages(product, images);
    }

    public ProductPageDto enrich(ProductPageDto page) {
        if (page == null) {
            return null;
        }
        List<ProductDto> items = page.items() == null ? List.of() : page.items();
        List<UUID> ids = items.stream().map(ProductDto::id).distinct().toList();
        Map<UUID, List<MediaImageDto>> images = batchFailOpen(ENTITY_PRODUCT, ids);
        List<ProductDto> enriched = items.stream()
                .map(item -> withImages(item, images.getOrDefault(item.id(), List.of())))
                .toList();
        return new ProductPageDto(
                enriched,
                page.page(),
                page.size(),
                page.totalElements(),
                page.totalPages()
        );
    }

    public List<MediaImageDto> banners() {
        return listFailOpen(ENTITY_SITE_BANNER, SITE_ENTITY_ID);
    }

    public List<MediaImageDto> bannersStrict() {
        return listForEntity(ENTITY_SITE_BANNER, SITE_ENTITY_ID);
    }

    private static final UUID SITE_ENTITY_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    public CustomerDto enrich(CustomerDto customer) {
        if (customer == null) {
            return null;
        }
        MediaImageDto avatar = first(listFailOpen(ENTITY_CUSTOMER, customer.customerId()));
        return withAvatar(customer, avatar);
    }

    public CustomerPageDto enrich(CustomerPageDto page) {
        if (page == null) {
            return null;
        }
        List<CustomerDto> items = page.items() == null ? List.of() : page.items();
        Map<UUID, List<MediaImageDto>> images = batchFailOpen(
                ENTITY_CUSTOMER,
                items.stream().map(CustomerDto::customerId).distinct().toList()
        );
        List<CustomerDto> enriched = items.stream()
                .map(item -> withAvatar(item, first(images.getOrDefault(item.customerId(), List.of()))))
                .toList();
        return new CustomerPageDto(
                enriched,
                page.page(),
                page.size(),
                page.totalElements(),
                page.totalPages()
        );
    }

    public SellerDto enrich(SellerDto seller) {
        if (seller == null) {
            return null;
        }
        MediaImageDto logo = first(listFailOpen(ENTITY_SELLER, seller.sellerId()));
        return withLogo(seller, logo);
    }

    public SellerPageDto enrich(SellerPageDto page) {
        if (page == null) {
            return null;
        }
        List<SellerDto> items = page.items() == null ? List.of() : page.items();
        Map<UUID, List<MediaImageDto>> images = batchFailOpen(
                ENTITY_SELLER,
                items.stream().map(SellerDto::sellerId).distinct().toList()
        );
        List<SellerDto> enriched = items.stream()
                .map(item -> withLogo(item, first(images.getOrDefault(item.sellerId(), List.of()))))
                .toList();
        return new SellerPageDto(
                enriched,
                page.page(),
                page.size(),
                page.totalElements(),
                page.totalPages()
        );
    }

    public UUID siteEntityId() {
        return SITE_ENTITY_ID;
    }

    private List<MediaImageDto> listFailOpen(String entityType, UUID entityId) {
        try {
            return listForEntity(entityType, entityId);
        } catch (RuntimeException exception) {
            logger.warn("Could not load media for {} {}: {}", entityType, entityId, exception.getMessage());
            return List.of();
        }
    }

    private Map<UUID, List<MediaImageDto>> batchFailOpen(String entityType, Collection<UUID> entityIds) {
        if (entityIds == null || entityIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = new ArrayList<>(new LinkedHashSet<>(entityIds));
        try {
            List<MediaAssetDto> assets = mediaClient.list(entityType, ids);
            Map<UUID, List<MediaImageDto>> grouped = new LinkedHashMap<>();
            for (MediaAssetDto asset : assets) {
                grouped.computeIfAbsent(asset.entityId(), key -> new ArrayList<>())
                        .add(toImage(asset));
            }
            Map<UUID, List<MediaImageDto>> immutable = new LinkedHashMap<>();
            grouped.forEach((key, value) -> immutable.put(key, List.copyOf(value)));
            return immutable;
        } catch (RuntimeException exception) {
            logger.warn("Could not load media for {} entities: {}", entityType, exception.getMessage());
            return Map.of();
        }
    }

    public static MediaImageDto toImage(MediaAssetDto asset) {
        String base = "/api/media/" + asset.id() + "/";
        return new MediaImageDto(
                asset.id(),
                asset.primary(),
                asset.position(),
                base + "original",
                base + "large",
                base + "medium",
                base + "thumb",
                asset.contentType(),
                asset.width(),
                asset.height()
        );
    }

    private ProductDto withImages(ProductDto product, List<MediaImageDto> images) {
        return new ProductDto(
                product.id(),
                product.sku(),
                product.sellerId(),
                product.name(),
                product.description(),
                product.unitPrice(),
                product.currency(),
                product.active(),
                product.availableQuantity(),
                product.lowStockThreshold(),
                product.lowStock(),
                product.stockVersion(),
                product.version(),
                product.createdAt(),
                product.updatedAt(),
                images
        );
    }

    private CustomerDto withAvatar(CustomerDto customer, MediaImageDto avatar) {
        return new CustomerDto(
                customer.customerId(),
                customer.email(),
                customer.name(),
                customer.createdAt(),
                customer.updatedAt(),
                avatar
        );
    }

    private SellerDto withLogo(SellerDto seller, MediaImageDto logo) {
        return new SellerDto(
                seller.sellerId(),
                seller.name(),
                seller.email(),
                seller.createdAt(),
                seller.updatedAt(),
                logo
        );
    }

    private MediaImageDto first(List<MediaImageDto> items) {
        return items == null || items.isEmpty() ? null : items.get(0);
    }
}
