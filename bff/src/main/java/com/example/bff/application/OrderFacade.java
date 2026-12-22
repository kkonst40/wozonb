package com.example.bff.application;

import com.example.bff.api.dto.CreateOrderRequest;
import com.example.bff.api.dto.CustomerNotificationResponse;
import com.example.bff.api.dto.CustomerOrderDetailResponse;
import com.example.bff.api.dto.OrderDetailResponse;
import com.example.bff.upstream.CartClient;
import com.example.bff.upstream.NotificationClient;
import com.example.bff.upstream.OrderClient;
import com.example.bff.upstream.PaymentClient;
import com.example.bff.upstream.UpstreamHttpException;
import com.example.bff.upstream.dto.NotificationDto;
import com.example.bff.upstream.dto.NotificationPageDto;
import com.example.bff.upstream.dto.OrderDto;
import com.example.bff.upstream.dto.OrderPageDto;
import com.example.bff.upstream.dto.PaymentDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class OrderFacade {

    private static final Logger logger = LoggerFactory.getLogger(OrderFacade.class);
    private static final int ORDER_NOTIFICATIONS_PAGE_SIZE = 100;

    private final OrderClient orderClient;
    private final PaymentClient paymentClient;
    private final NotificationClient notificationClient;
    private final CartClient cartClient;

    public OrderFacade(
            OrderClient orderClient,
            PaymentClient paymentClient,
            NotificationClient notificationClient,
            CartClient cartClient
    ) {
        this.orderClient = orderClient;
        this.paymentClient = paymentClient;
        this.notificationClient = notificationClient;
        this.cartClient = cartClient;
    }

    public OrderClient.CreateOrderResult createOrder(
            UUID customerId,
            CreateOrderRequest request,
            String idempotencyKey
    ) {
        String key = IdempotencyKeys.require(idempotencyKey);
        CreateOrderBody body = new CreateOrderBody(
                customerId,
                request.paymentMethodId(),
                request.currency(),
                request.items().stream()
                        .map(item -> new CreateOrderItemBody(item.productId(), item.quantity()))
                        .toList()
        );
        OrderClient.CreateOrderResult result = orderClient.create(body, key);
        if (result.status() == 201) {
            clearCartQuietly(customerId);
        }
        return result;
    }

    private void clearCartQuietly(UUID customerId) {
        try {
            cartClient.clearCart(customerId);
        } catch (RuntimeException exception) {
            logger.warn("Could not clear cart for customer {} after order creation", customerId, exception);
        }
    }

    public OrderPageDto listCustomerOrders(UUID customerId, String status, int page, int size) {
        return orderClient.list(customerId, status, page, size);
    }

    public OrderPageDto listAdminOrders(UUID customerId, String status, int page, int size) {
        return orderClient.list(customerId, status, page, size);
    }

    public CustomerOrderDetailResponse getCustomerOrder(UUID customerId, UUID orderId) {
        OrderDto order = fetchOrder(orderId);
        if (!customerId.equals(order.customerId())) {
            throw new BffNotFoundException("order_not_found", "Order not found: " + orderId);
        }
        Aggregated aggregated = aggregate(order);
        List<CustomerNotificationResponse> notifications = aggregated.notifications().items() == null
                ? List.of()
                : aggregated.notifications().items().stream()
                        .map(CustomerViewMapper::notification)
                        .toList();
        return new CustomerOrderDetailResponse(
                aggregated.order(),
                CustomerViewMapper.payment(aggregated.payment()),
                notifications
        );
    }

    public OrderDetailResponse getAdminOrder(UUID orderId) {
        Aggregated aggregated = aggregate(fetchOrder(orderId));
        List<NotificationDto> notifications = aggregated.notifications().items() == null
                ? List.of()
                : aggregated.notifications().items();
        return new OrderDetailResponse(
                aggregated.order(),
                aggregated.payment(),
                notifications
        );
    }

    private OrderDto fetchOrder(UUID orderId) {
        try {
            return orderClient.get(orderId);
        } catch (UpstreamHttpException exception) {
            if (exception.status() == 404) {
                throw new BffNotFoundException("order_not_found", "Order not found: " + orderId);
            }
            throw exception;
        }
    }

    private Aggregated aggregate(OrderDto order) {
        PaymentDto payment = null;
        try {
            payment = paymentClient.getPaymentByOrderId(order.id());
        } catch (UpstreamHttpException exception) {
            if (exception.status() != 404) {
                throw exception;
            }
        }
        NotificationPageDto notificationPage = notificationClient.list(
                order.customerId(),
                order.id(),
                null,
                null,
                null,
                0,
                ORDER_NOTIFICATIONS_PAGE_SIZE
        );
        NotificationPageDto notifications = notificationPage == null
                ? new NotificationPageDto(List.of(), 0, 0, 0, 0)
                : notificationPage;
        return new Aggregated(order, payment, notifications);
    }

    private record Aggregated(
            OrderDto order,
            PaymentDto payment,
            NotificationPageDto notifications
    ) {
    }

    private record CreateOrderBody(
            UUID customerId,
            UUID paymentMethodId,
            String currency,
            List<CreateOrderItemBody> items
    ) {
    }

    private record CreateOrderItemBody(UUID productId, int quantity) {
    }
}
