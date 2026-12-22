package com.example.payment.application;

import com.example.payment.domain.PaymentStatus;
import com.example.payment.repository.PaymentRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentQueryServiceTest {

    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final PaymentRepository paymentRepository = mock(PaymentRepository.class);
    private final PaymentQueryService service = new PaymentQueryService(paymentRepository);

    @Test
    void getByIdReturnsPaymentViewAndRejectsUnknownPayment() {
        PaymentView view = view("SUCCEEDED");
        when(paymentRepository.findViewByPaymentId(PAYMENT_ID)).thenReturn(Optional.of(view));

        assertSame(view, service.getById(PAYMENT_ID));

        when(paymentRepository.findViewByPaymentId(PAYMENT_ID)).thenReturn(Optional.empty());
        PaymentNotFoundException exception = assertThrows(
                PaymentNotFoundException.class,
                () -> service.getById(PAYMENT_ID)
        );
        assertEquals("Payment not found: " + PAYMENT_ID, exception.getMessage());
    }

    @Test
    void getByOrderIdReturnsPaymentViewAndRejectsUnknownOrder() {
        PaymentView view = view("DECLINED");
        when(paymentRepository.findViewByOrderId(ORDER_ID)).thenReturn(Optional.of(view));

        assertSame(view, service.getByOrderId(ORDER_ID));

        when(paymentRepository.findViewByOrderId(ORDER_ID)).thenReturn(Optional.empty());
        PaymentNotFoundException exception = assertThrows(
                PaymentNotFoundException.class,
                () -> service.getByOrderId(ORDER_ID)
        );
        assertEquals("Payment for order " + ORDER_ID + " was not found", exception.getMessage());
    }

    @Test
    void listReturnsEmptyPageWithoutQueryingItemsWhenTotalIsZero() {
        when(paymentRepository.countPaymentViews(CUSTOMER_ID, PaymentStatus.FAILED)).thenReturn(0L);

        PaymentQueryService.PaymentPageResult result =
                service.list(CUSTOMER_ID, PaymentStatus.FAILED, 3, 25);

        assertEquals(List.of(), result.items());
        assertEquals(3, result.page());
        assertEquals(25, result.size());
        assertEquals(0L, result.totalElements());
        assertEquals(0, result.totalPages());
        verify(paymentRepository, never()).findPaymentViews(
                any(), any(), anyInt(), anyLong());
    }

    @Test
    void listComputesOffsetAndTotalPagesWithFilters() {
        List<PaymentView> pageItems = List.of(view("SUCCEEDED"), view("DECLINED"));
        when(paymentRepository.countPaymentViews(CUSTOMER_ID, PaymentStatus.SUCCEEDED)).thenReturn(5L);
        when(paymentRepository.findPaymentViews(CUSTOMER_ID, PaymentStatus.SUCCEEDED, 2, 4L))
                .thenReturn(pageItems);

        PaymentQueryService.PaymentPageResult result =
                service.list(CUSTOMER_ID, PaymentStatus.SUCCEEDED, 2, 2);

        assertSame(pageItems, result.items());
        assertEquals(2, result.page());
        assertEquals(2, result.size());
        assertEquals(5L, result.totalElements());
        assertEquals(3, result.totalPages());
    }

    @Test
    void listUsesLongOffsetForLargePageAndAllowsNullFilters() {
        when(paymentRepository.countPaymentViews(null, null)).thenReturn(1L);
        when(paymentRepository.findPaymentViews(null, null, 100, 3_000_000_000L))
                .thenReturn(List.of());

        PaymentQueryService.PaymentPageResult result =
                service.list(null, null, 30_000_000, 100);

        assertTrue(result.items().isEmpty());
        assertEquals(1, result.totalPages());
        verify(paymentRepository).findPaymentViews(null, null, 100, 3_000_000_000L);
    }

    @Test
    void listRoundsTotalPagesUp() {
        when(paymentRepository.countPaymentViews(CUSTOMER_ID, null)).thenReturn(5L);
        when(paymentRepository.findPaymentViews(CUSTOMER_ID, null, 20, 0L))
                .thenReturn(List.of(view("SUCCEEDED")));

        PaymentQueryService.PaymentPageResult result =
                service.list(CUSTOMER_ID, null, 0, 20);

        assertEquals(1, result.items().size());
        assertEquals(1, result.totalPages());
    }

    private PaymentView view(String status) {
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        return new PaymentView(
                PAYMENT_ID,
                ORDER_ID,
                CUSTOMER_ID,
                status,
                new BigDecimal("42.50"),
                "USD",
                UUID.randomUUID(),
                "visa",
                "4242",
                null,
                null,
                "gw_1",
                1,
                0,
                0,
                null,
                now,
                now.plusSeconds(2)
        );
    }
}
