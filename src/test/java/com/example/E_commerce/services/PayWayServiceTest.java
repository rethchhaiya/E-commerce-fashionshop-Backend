package com.example.E_commerce.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.example.E_commerce.dto.responses.PayWayQrResponse;
import com.example.E_commerce.dto.responses.PaymentResponse;
import com.example.E_commerce.exception.InvalidOrderRequestException;
import com.example.E_commerce.exception.InvalidOrderStateException;
import com.example.E_commerce.exception.InvalidPaymentAmountException;
import com.example.E_commerce.mappers.PaymentMapper;
import com.example.E_commerce.models.Customer;
import com.example.E_commerce.models.Order;
import com.example.E_commerce.models.OrderStatus;
import com.example.E_commerce.models.Payment;
import com.example.E_commerce.models.PaymentMethod;
import com.example.E_commerce.models.PaymentStatus;
import com.example.E_commerce.payway.PayWayClient;
import com.example.E_commerce.payway.PayWayProperties;
import com.example.E_commerce.payway.dto.PayWayCheckTransactionResponse;
import com.example.E_commerce.payway.dto.PayWayGenerateQrResponse;
import com.example.E_commerce.repository.OrderItemRepository;
import com.example.E_commerce.repository.OrderRepository;
import com.example.E_commerce.repository.PaymentRepository;
import com.example.E_commerce.security.CurrentUserService;

@ExtendWith(MockitoExtension.class)
class PayWayServiceTest {

    @Mock
    private PayWayClient client;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PaymentService paymentService;

    @Mock
    private OrderItemRepository orderItemRepository;

    @Mock
    private InventoryService inventoryService;

    @Mock
    private CurrentUserService currentUserService;

    private PayWayService payWayService;

    private Customer customer;
    private Order order;
    private Payment payment;

    @BeforeEach
    void setUp(){
        PayWayProperties properties = new PayWayProperties();
        properties.setMerchantId("ec000002");
        properties.setApiKey("secret");

        payWayService = new PayWayService(properties, client, paymentRepository, orderRepository, paymentService,
                                          new PaymentMapper());

        customer = new Customer();
        customer.setId(1L);

        order = new Order();
        order.setId(1L);
        order.setCustomer(customer);
        order.setTotal(new BigDecimal("49.98"));
        order.setStatus(OrderStatus.pending);

        payment = new Payment();
        payment.setId(10L);
        payment.setOrder(order);
        payment.setMethod(PaymentMethod.payway);
        payment.setAmount(new BigDecimal("49.98"));
        payment.setStatus(PaymentStatus.pending);
        payment.setPaywayTranId("PW123");
    }

    @Test
    void verifyMarksPaymentPaidWhenApproved(){
        when(paymentService.requireAccessiblePayment(10L)).thenReturn(payment);
        when(client.checkTransaction("PW123"))
            .thenReturn(response("00", 0, "APPROVED", new BigDecimal("49.98"), "123456"));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(paymentService.applyStatus(any(), any(), any(), any(), any())).thenReturn(new PaymentResponse());

        payWayService.verify(10L);

        verify(paymentService).applyStatus(eq(payment), eq(order), eq(PaymentStatus.paid), eq("123456"), eq(1L));
        assertThat(payment.getPaywayApv()).isEqualTo("123456");
        assertThat(payment.getPaywayStatus()).isEqualTo("APPROVED");
    }

    @Test
    void verifyKeepsPaymentPendingWhenPayWayIsPending(){
        when(paymentService.requireAccessiblePayment(10L)).thenReturn(payment);
        when(client.checkTransaction("PW123"))
            .thenReturn(response("00", 2, "PENDING", new BigDecimal("49.98"), ""));

        payWayService.verify(10L);

        verify(paymentService, never()).applyStatus(any(), any(), any(), any(), any());
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.pending);
    }

    @Test
    void verifyMarksPaymentFailedWhenDeclined(){
        when(paymentService.requireAccessiblePayment(10L)).thenReturn(payment);
        when(client.checkTransaction("PW123"))
            .thenReturn(response("00", 3, "DECLINED", new BigDecimal("49.98"), ""));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(paymentService.applyStatus(any(), any(), any(), any(), any())).thenReturn(new PaymentResponse());

        payWayService.verify(10L);

        verify(paymentService).applyStatus(eq(payment), eq(order), eq(PaymentStatus.failed), eq("PW123"), eq(1L));
    }

    @Test
    void verifyMarksPaymentRefundedWhenRefunded(){
        payment.setStatus(PaymentStatus.paid);
        when(paymentService.requireAccessiblePayment(10L)).thenReturn(payment);
        when(client.checkTransaction("PW123"))
            .thenReturn(response("00", 4, "REFUNDED", new BigDecimal("49.98"), "123456"));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(paymentService.applyStatus(any(), any(), any(), any(), any())).thenReturn(new PaymentResponse());

        payWayService.verify(10L);

        verify(paymentService).applyStatus(eq(payment), eq(order), eq(PaymentStatus.refunded), eq("123456"), eq(1L));
    }

    @Test
    void verifyRejectsApprovedAmountThatDoesNotMatch(){
        when(paymentService.requireAccessiblePayment(10L)).thenReturn(payment);
        when(client.checkTransaction("PW123"))
            .thenReturn(response("00", 0, "APPROVED", new BigDecimal("40.00"), "123456"));

        assertThatThrownBy(() -> payWayService.verify(10L))
            .isInstanceOf(InvalidPaymentAmountException.class)
            .hasMessageContaining("does not match");

        verify(paymentService, never()).applyStatus(any(), any(), any(), any(), any());
    }

    @Test
    void verifyTreatsUnknownTransactionAsPending(){
        when(paymentService.requireAccessiblePayment(10L)).thenReturn(payment);
        when(client.checkTransaction("PW123"))
            .thenReturn(new PayWayCheckTransactionResponse(
                null, new PayWayCheckTransactionResponse.PayWayStatus("6", "Transaction not found", "PW123")));

        payWayService.verify(10L);

        verify(paymentService, never()).applyStatus(any(), any(), any(), any(), any());
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.pending);
    }

    @Test
    void createQrGeneratesAndCachesQr(){
        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);
        when(paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            eq(1L), eq(PaymentMethod.payway), eq(PaymentStatus.pending))).thenReturn(List.of());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment saved = invocation.getArgument(0);

            if(saved.getId() == null){
                saved.setId(20L);
            }

            return saved;
        });
        when(client.buildQrRequest(any(), any(), any(), any())).thenReturn(Map.of("tran_id", "VR1"));
        when(client.generateQr(any())).thenReturn(qrResponse(new BigDecimal("49.98")));

        PayWayQrResponse response = payWayService.createQr(1L);

        assertThat(response.getQrString()).isEqualTo("00020101");
        assertThat(response.getQrImage()).startsWith("data:image/png;base64,");
        assertThat(response.getAbapayDeeplink()).isEqualTo("abamobilebank://pay");
        assertThat(response.getExpiresAt()).isAfter(LocalDateTime.now());

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository, times(2)).save(captor.capture());
        Payment saved = captor.getAllValues().get(1);

        assertThat(saved.getPaywayQrString()).isEqualTo("00020101");
        assertThat(saved.getPaywayQrImage()).startsWith("data:image/png;base64,");
        assertThat(saved.getPaywayQrExpiresAt()).isAfter(LocalDateTime.now());
    }

    @Test
    void createQrReusesCachedUnexpiredQr(){
        Payment cached = new Payment();
        cached.setId(30L);
        cached.setOrder(order);
        cached.setMethod(PaymentMethod.payway);
        cached.setAmount(new BigDecimal("49.98"));
        cached.setStatus(PaymentStatus.pending);
        cached.setPaywayTranId("VR30");
        cached.setPaywayQrString("cached-qr");
        cached.setPaywayQrImage("cached-image");
        cached.setPaywayQrExpiresAt(LocalDateTime.now().plusMinutes(10));

        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);
        when(paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            eq(1L), eq(PaymentMethod.payway), eq(PaymentStatus.pending))).thenReturn(List.of(cached));

        PayWayQrResponse response = payWayService.createQr(1L);

        assertThat(response.getQrString()).isEqualTo("cached-qr");
        verify(client, never()).generateQr(any());
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void createQrCreatesNewPaymentWhenCachedQrExpired(){
        Payment expired = new Payment();
        expired.setId(30L);
        expired.setOrder(order);
        expired.setMethod(PaymentMethod.payway);
        expired.setAmount(new BigDecimal("49.98"));
        expired.setStatus(PaymentStatus.pending);
        expired.setPaywayTranId("VR30");
        expired.setPaywayQrString("expired-qr");
        expired.setPaywayQrExpiresAt(LocalDateTime.now().minusMinutes(1));

        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);
        when(paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            eq(1L), eq(PaymentMethod.payway), eq(PaymentStatus.pending))).thenReturn(List.of(expired));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment saved = invocation.getArgument(0);

            if(saved.getId() == null){
                saved.setId(40L);
            }

            return saved;
        });
        when(client.buildQrRequest(any(), any(), any(), any())).thenReturn(Map.of());
        when(client.generateQr(any())).thenReturn(qrResponse(new BigDecimal("49.98")));

        PayWayQrResponse response = payWayService.createQr(1L);

        assertThat(response.getQrString()).isEqualTo("00020101");
        assertThat(response.getPaymentId()).isEqualTo(40L);
        verify(client).generateQr(any());
    }

    @Test
    void createQrRejectsAmountThatDoesNotMatch(){
        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);
        when(paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            eq(1L), eq(PaymentMethod.payway), eq(PaymentStatus.pending))).thenReturn(List.of());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(client.buildQrRequest(any(), any(), any(), any())).thenReturn(Map.of());
        when(client.generateQr(any())).thenReturn(qrResponse(new BigDecimal("40.00")));

        assertThatThrownBy(() -> payWayService.createQr(1L))
            .isInstanceOf(InvalidPaymentAmountException.class)
            .hasMessageContaining("does not match");
    }

    @Test
    void createQrRejectsOrderThatIsNotPending(){
        order.setStatus(OrderStatus.paid);
        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);

        assertThatThrownBy(() -> payWayService.createQr(1L))
            .isInstanceOf(InvalidOrderRequestException.class)
            .hasMessageContaining("not payable");

        verify(client, never()).generateQr(any());
    }

    @Test
    void createCheckoutReusesPendingPaywayPayment(){
        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);
        when(paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            eq(1L), eq(PaymentMethod.payway), eq(PaymentStatus.pending))).thenReturn(List.of(payment));
        when(client.buildCheckoutForm(any(), any(), any(), any())).thenReturn(Map.of());

        var response = payWayService.createCheckout(1L);

        assertThat(response.getPaymentId()).isEqualTo(10L);
        verify(paymentRepository, never()).save(any(Payment.class));
        verify(paymentService, never()).requireNoActivePayment(any());
    }

    @Test
    void createCheckoutRejectsWhenAnotherActivePaymentExists(){
        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);
        when(paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            eq(1L), eq(PaymentMethod.payway), eq(PaymentStatus.pending))).thenReturn(List.of());
        doThrow(new InvalidOrderStateException("This order already has an active payment"))
            .when(paymentService).requireNoActivePayment(1L);

        assertThatThrownBy(() -> payWayService.createCheckout(1L))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("This order already has an active payment");

        verify(paymentRepository, never()).save(any(Payment.class));
        verify(client, never()).buildCheckoutForm(any(), any(), any(), any());
    }

    @Test
    void createQrRejectsWhenActivePaymentIsNotReusableQr(){
        when(paymentService.requireAccessibleOrder(1L)).thenReturn(order);
        when(paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            eq(1L), eq(PaymentMethod.payway), eq(PaymentStatus.pending))).thenReturn(List.of(payment));
        doThrow(new InvalidOrderStateException("This order already has an active payment"))
            .when(paymentService).requireNoActivePayment(1L);

        assertThatThrownBy(() -> payWayService.createQr(1L))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("This order already has an active payment");

        verify(paymentRepository, never()).save(any(Payment.class));
        verify(client, never()).generateQr(any());
    }

    @Test
    void verifyApprovedForRefundedOrderDoesNotApplyStockOrChangeOrder(){
        PaymentService realPaymentService = new PaymentService(paymentRepository, orderRepository,
                                                               orderItemRepository, inventoryService,
                                                               new PaymentMapper(), currentUserService);
        PayWayProperties properties = new PayWayProperties();
        properties.setMerchantId("ec000002");
        properties.setApiKey("secret");
        PayWayService service = new PayWayService(properties, client, paymentRepository, orderRepository,
                                                  realPaymentService, new PaymentMapper());

        order.setStatus(OrderStatus.refunded);
        order.setStockApplied(false);
        payment.setStatus(PaymentStatus.pending);

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(client.checkTransaction("PW123"))
            .thenReturn(response("00", 0, "APPROVED", new BigDecimal("49.98"), "123456"));
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));

        PaymentResponse response = service.verify(10L);

        assertThat(response.getStatus()).isEqualTo(PaymentStatus.pending);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.pending);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.refunded);
        assertThat(order.isStockApplied()).isFalse();
        verifyNoInteractions(inventoryService);
    }

    private PayWayGenerateQrResponse qrResponse(BigDecimal amount){
        return new PayWayGenerateQrResponse(
            new PayWayGenerateQrResponse.PayWayStatus("0", "Success", "trace"),
            amount,
            "USD",
            "00020101",
            "data:image/png;base64,AAA",
            "abamobilebank://pay",
            "https://apps.apple.com/aba",
            "https://play.google.com/aba");
    }

    private PayWayCheckTransactionResponse response(String code, int statusCode, String status, BigDecimal total, String apv){
        return new PayWayCheckTransactionResponse(
            new PayWayCheckTransactionResponse.PayWayTransactionData(
                statusCode, total, total, total, "USD", status, apv, "2026-01-01 00:00:00"),
            new PayWayCheckTransactionResponse.PayWayStatus(code, "Success", "PW123"));
    }
}
