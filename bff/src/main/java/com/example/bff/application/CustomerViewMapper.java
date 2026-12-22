package com.example.bff.application;

import com.example.bff.api.dto.CustomerNotificationPageResponse;
import com.example.bff.api.dto.CustomerNotificationResponse;
import com.example.bff.api.dto.CustomerPaymentMethodResponse;
import com.example.bff.api.dto.CustomerPaymentResponse;
import com.example.bff.api.dto.CustomerProductPageResponse;
import com.example.bff.api.dto.CustomerProductResponse;
import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.upstream.dto.NotificationDto;
import com.example.bff.upstream.dto.NotificationPageDto;
import com.example.bff.upstream.dto.PaymentDto;
import com.example.bff.upstream.dto.PaymentMethodDto;
import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductPageDto;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class CustomerViewMapper {

    private CustomerViewMapper() {
    }

    public static CustomerProductResponse product(ProductDto product) {
        return product(product, product.images() == null ? List.of() : product.images());
    }

    public static CustomerProductResponse product(ProductDto product, List<MediaImageDto> images) {
        return new CustomerProductResponse(
                product.id(),
                product.sku(),
                product.sellerId(),
                product.name(),
                product.description(),
                product.unitPrice(),
                product.currency(),
                product.active(),
                product.availableQuantity(),
                product.lowStock(),
                images == null ? List.of() : List.copyOf(images)
        );
    }

    public static CustomerProductPageResponse productPage(ProductPageDto page) {
        return productPage(page, Map.of());
    }

    public static CustomerProductPageResponse productPage(
            ProductPageDto page,
            Map<UUID, List<MediaImageDto>> imagesByProduct
    ) {
        Map<UUID, List<MediaImageDto>> images = imagesByProduct == null ? Map.of() : imagesByProduct;
        List<CustomerProductResponse> items = page.items() == null
                ? List.of()
                : page.items().stream()
                        .map(product -> product(
                                product,
                                images.containsKey(product.id())
                                        ? images.get(product.id())
                                        : product.images() == null ? List.of() : product.images()
                        ))
                        .toList();
        return new CustomerProductPageResponse(
                items,
                page.page(),
                page.size(),
                page.totalElements(),
                page.totalPages()
        );
    }

    public static CustomerPaymentMethodResponse paymentMethod(PaymentMethodDto method) {
        return new CustomerPaymentMethodResponse(
                method.id(),
                method.brand(),
                method.last4(),
                method.expMonth(),
                method.expYear(),
                method.status(),
                method.isDefault(),
                method.createdAt(),
                method.revokedAt()
        );
    }

    public static CustomerPaymentResponse payment(PaymentDto payment) {
        if (payment == null) {
            return null;
        }
        return new CustomerPaymentResponse(
                payment.paymentId(),
                payment.orderId(),
                customerPaymentStatus(payment.status()),
                payment.amount(),
                payment.currency(),
                payment.cardBrand(),
                payment.cardLast4(),
                failureReason(payment),
                payment.createdAt(),
                payment.completedAt()
        );
    }

    public static CustomerNotificationResponse notification(NotificationDto notification) {
        return new CustomerNotificationResponse(
                notification.id(),
                notification.orderId(),
                notification.type(),
                notification.subject(),
                notification.body(),
                notification.status(),
                notification.createdAt(),
                notification.readAt()
        );
    }

    public static CustomerNotificationPageResponse notificationPage(NotificationPageDto page) {
        List<CustomerNotificationResponse> items = page.items() == null
                ? List.of()
                : page.items().stream().map(CustomerViewMapper::notification).toList();
        return new CustomerNotificationPageResponse(
                items,
                page.page(),
                page.size(),
                page.totalElements(),
                page.totalPages()
        );
    }

    private static String customerPaymentStatus(String status) {
        if (status == null) {
            return "PENDING";
        }
        return switch (status) {
            case "SUCCEEDED" -> "SUCCEEDED";
            case "DECLINED" -> "DECLINED";
            case "FAILED" -> "FAILED";
            default -> "PENDING";
        };
    }

    private static String failureReason(PaymentDto payment) {
        if ("DECLINED".equals(payment.status())) {
            if ("insufficient_funds".equals(payment.declineCode())) {
                return "Insufficient funds";
            }
            return "Payment was declined";
        }
        if ("FAILED".equals(payment.status())) {
            return "Payment could not be processed";
        }
        return null;
    }
}
