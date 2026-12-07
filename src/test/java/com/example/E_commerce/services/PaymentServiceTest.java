package com.example.E_commerce.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.example.E_commerce.dto.requests.PaymentRequest;
import com.example.E_commerce.dto.requests.PaymentStatusRequest;
import com.example.E_commerce.dto.responses.PaymentResponse;
import com.example.E_commerce.exception.InvalidOrderStateException;
import com.example.E_commerce.exception.InvalidPaymentAmountException;
import com.example.E_commerce.mappers.PaymentMapper;
import com.example.E_commerce.models.Customer;
import com.example.E_commerce.models.InventoryReason;
import com.example.E_commerce.models.Order;
import com.example.E_commerce.models.OrderItem;
import com.example.E_commerce.models.OrderStatus;
import com.example.E_commerce.models.Payment;
import com.example.E_commerce.models.PaymentMethod;
import com.example.E_commerce.models.PaymentStatus;
import com.example.E_commerce.models.Role;
import com.example.E_commerce.repository.OrderItemRepository;
import com.example.E_commerce.repository.OrderRepository;
import com.example.E_commerce.repository.PaymentRepository;
import com.example.E_commerce.security.CurrentUserService;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderItemRepository orderItemRepository;

    @Mock
    private InventoryService inventoryService;

    @Mock
    private CurrentUserService currentUserService;

    private final PaymentMapper paymentMapper = new PaymentMapper();

    private PaymentService paymentService;

    private Customer customer;
    private Order order;

    @BeforeEach
    void setUp(){
        paymentService = new PaymentService(paymentRepository, orderRepository, orderItemRepository, inventoryService, paymentMapper, currentUserService);

        customer = new Customer();
        customer.setId(1L);
        customer.setEmail("user@test.local");
        customer.setRole(Role.USER);

        order = new Order();
        order.setId(1L);
        order.setCustomer(customer);
        order.setStatus(OrderStatus.pending);
        order.setSubtotal(new BigDecimal("49.98"));
        order.setDiscount(BigDecimal.ZERO);
        order.setTotal(new BigDecimal("49.98"));
    }

    @Test
    void createLeavesPaidAtNullUntilPaid(){
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment payment = invocation.getArgument(0);
            payment.setId(10L);
            return payment;
        });

        PaymentResponse response = paymentService.create(request("49.98"));

        assertThat(response.getId()).isEqualTo(10L);
        assertThat(response.getStatus()).isEqualTo(PaymentStatus.pending);
        assertThat(response.getPaidAt()).isNull();

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        assertThat(captor.getValue().getPaidAt()).isNull();
        verifyNoInteractions(inventoryService);
    }

    @Test
    void createRejectsAmountThatDoesNotEqualOrderTotal(){
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.create(request("40.00")))
            .isInstanceOf(InvalidPaymentAmountException.class)
            .hasMessageContaining("must equal the order total")
            .hasMessageContaining("49.98");

        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsAmountThatDoesNotEqualOrderTotal(){
        Payment payment = new Payment();
        payment.setId(10L);
        payment.setOrder(order);
        payment.setMethod(PaymentMethod.card);
        payment.setAmount(new BigDecimal("49.98"));
        payment.setStatus(PaymentStatus.pending);

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.update(10L, request("40.00")))
            .isInstanceOf(InvalidPaymentAmountException.class)
            .hasMessageContaining("must equal the order total");

        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsWhenPaymentIsPaid(){
        Payment payment = paidPayment("49.98");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        PaymentRequest request = request("40.00");
        request.setMethod(PaymentMethod.bank_transfer);

        assertThatThrownBy(() -> paymentService.update(10L, request))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("Only pending payments can be updated");

        assertThat(payment.getAmount()).isEqualByComparingTo("49.98");
        assertThat(payment.getMethod()).isEqualTo(PaymentMethod.card);
        assertThat(payment.getOrder().getId()).isEqualTo(1L);
        assertThat(payment.getTransectionRef()).isEqualTo("REF-10");
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsWhenPaymentIsFailed(){
        Payment payment = pendingPayment("49.98");
        payment.setStatus(PaymentStatus.failed);
        payment.setTransectionRef("REF-10");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.update(10L, request("49.98")))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("Only pending payments can be updated");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.failed);
        assertThat(payment.getAmount()).isEqualByComparingTo("49.98");
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsWhenPaymentIsRefunded(){
        Payment payment = pendingPayment("49.98");
        payment.setStatus(PaymentStatus.refunded);
        payment.setTransectionRef("REF-10");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.update(10L, request("49.98")))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("Only pending payments can be updated");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.refunded);
        assertThat(payment.getAmount()).isEqualByComparingTo("49.98");
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateAllowsPendingPaymentWithinRules(){
        Payment payment = pendingPayment("49.98");
        payment.setTransectionRef("OLD");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(paymentRepository.existsByOrder_IdAndStatusInAndIdNot(
            1L, List.of(PaymentStatus.pending, PaymentStatus.paid), 10L)).thenReturn(false);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentRequest request = request("49.98");
        request.setMethod(PaymentMethod.bank_transfer);
        request.setTransectionRef("NEW-REF");

        PaymentResponse response = paymentService.update(10L, request);

        assertThat(response.getMethod()).isEqualTo(PaymentMethod.bank_transfer);
        assertThat(response.getAmount()).isEqualByComparingTo("49.98");
        assertThat(response.getTransectionRef()).isEqualTo("NEW-REF");
        assertThat(response.getStatus()).isEqualTo(PaymentStatus.pending);
        verify(paymentRepository).save(payment);
    }

    @Test
    void updateRejectsPendingPaymentMovedToNonPendingOrder(){
        Payment payment = pendingPayment("49.98");
        Order shippedOrder = new Order();
        shippedOrder.setId(2L);
        shippedOrder.setCustomer(customer);
        shippedOrder.setStatus(OrderStatus.shipped);
        shippedOrder.setTotal(new BigDecimal("49.98"));

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findById(2L)).thenReturn(Optional.of(shippedOrder));

        PaymentRequest request = request("49.98");
        request.setOrderId(2L);

        assertThatThrownBy(() -> paymentService.update(10L, request))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("Payments can only be updated for pending orders");

        assertThat(payment.getOrder().getId()).isEqualTo(1L);
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsPendingPaymentMovedToOrderWithOtherActivePayment(){
        Payment payment = pendingPayment("49.98");
        Order otherOrder = new Order();
        otherOrder.setId(2L);
        otherOrder.setCustomer(customer);
        otherOrder.setStatus(OrderStatus.pending);
        otherOrder.setTotal(new BigDecimal("49.98"));

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findById(2L)).thenReturn(Optional.of(otherOrder));
        when(paymentRepository.existsByOrder_IdAndStatusIn(
            2L, List.of(PaymentStatus.pending, PaymentStatus.paid))).thenReturn(true);

        PaymentRequest request = request("49.98");
        request.setOrderId(2L);

        // V20 partial unique index is a backstop; service-level check gives this explicit 409.
        assertThatThrownBy(() -> paymentService.update(10L, request))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("This order already has an active payment");

        assertThat(payment.getOrder().getId()).isEqualTo(1L);
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsPendingPayWayPayment(){
        Payment payment = pendingPayment("49.98");
        payment.setMethod(PaymentMethod.payway);
        payment.setPaywayTranId("PW1234567890123456");
        payment.setTransectionRef("OLD");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        PaymentRequest request = request("49.98");
        request.setTransectionRef("NEW");

        assertThatThrownBy(() -> paymentService.update(10L, request))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("PayWay payments cannot be updated");

        assertThat(payment.getTransectionRef()).isEqualTo("OLD");
        assertThat(payment.getPaywayTranId()).isEqualTo("PW1234567890123456");
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsSettingMethodToPayWay(){
        Payment payment = pendingPayment("49.98");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        PaymentRequest request = request("49.98");
        request.setMethod(PaymentMethod.payway);

        assertThatThrownBy(() -> paymentService.update(10L, request))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("PayWay payments can only be created through the PayWay endpoints");

        assertThat(payment.getMethod()).isEqualTo(PaymentMethod.card);
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateRejectsWhenUserDoesNotOwnPayment(){
        Payment payment = pendingPayment("49.98");

        Customer other = new Customer();
        other.setId(2L);
        other.setEmail("other@test.local");
        other.setRole(Role.USER);

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(other);
        when(currentUserService.isAdmin(other)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.update(10L, request("49.98")))
            .isInstanceOf(com.example.E_commerce.exception.ResourceNotFoundException.class)
            .hasMessage("Order not found with id: 1");

        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void updateStatusRecordsSaleWhenFirstPaid(){
        Payment payment = pendingPayment("49.98");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderId(1L)).thenReturn(List.of(orderItem(5L, 2)));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse response = paymentService.updateStatus(10L, statusRequest(PaymentStatus.paid));

        assertThat(response.getStatus()).isEqualTo(PaymentStatus.paid);
        assertThat(response.getPaidAt()).isNotNull();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.paid);
        assertThat(order.isStockApplied()).isTrue();
        verify(inventoryService).recordSale(5L, 2, 1L, 1L, null);
        verify(paymentRepository).save(payment);
        verify(orderRepository).save(order);
    }

    @Test
    void updateStatusRejectsPaidWhenAmountDoesNotEqualOrderTotal(){
        Payment payment = pendingPayment("40.00");

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.updateStatus(10L, statusRequest(PaymentStatus.paid)))
            .isInstanceOf(InvalidPaymentAmountException.class)
            .hasMessageContaining("must equal the order total");

        verify(paymentRepository, never()).save(any(Payment.class));
        verify(orderRepository, never()).save(any(Order.class));
        verifyNoInteractions(inventoryService, orderItemRepository);
    }

    @Test
    void createRejectsPaymentForZeroTotalOrder(){
        order.setDiscount(new BigDecimal("49.98"));
        order.setTotal(BigDecimal.ZERO);

        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.create(request("0.00")))
            .isInstanceOf(InvalidPaymentAmountException.class)
            .hasMessage("Order total must be greater than zero");

        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void createRejectsWhenOrderAlreadyHasActivePayment(){
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(paymentRepository.existsByOrder_IdAndStatusIn(
            1L, List.of(PaymentStatus.pending, PaymentStatus.paid))).thenReturn(true);

        assertThatThrownBy(() -> paymentService.create(request("49.98")))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("This order already has an active payment");

        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void applyStatusRejectsFailedToPaidWhenAnotherActivePaymentExists(){
        Payment payment = pendingPayment("49.98");
        payment.setStatus(PaymentStatus.failed);

        when(paymentRepository.existsByOrder_IdAndStatusInAndIdNot(
            1L, List.of(PaymentStatus.pending, PaymentStatus.paid), 10L)).thenReturn(true);

        assertThatThrownBy(() -> paymentService.applyStatus(payment, order, PaymentStatus.paid, null, 1L))
            .isInstanceOf(InvalidOrderStateException.class)
            .hasMessage("This order already has an active payment");

        verify(paymentRepository, never()).save(any(Payment.class));
        verifyNoInteractions(inventoryService, orderItemRepository);
    }

    @Test
    void applyStatusAllowsFailedToPaidWhenNoOtherActivePayment(){
        Payment payment = pendingPayment("49.98");
        payment.setStatus(PaymentStatus.failed);

        when(paymentRepository.existsByOrder_IdAndStatusInAndIdNot(
            1L, List.of(PaymentStatus.pending, PaymentStatus.paid), 10L)).thenReturn(false);
        when(orderItemRepository.findByOrderId(1L)).thenReturn(List.of(orderItem(5L, 2)));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse response = paymentService.applyStatus(payment, order, PaymentStatus.paid, null, 1L);

        assertThat(response.getStatus()).isEqualTo(PaymentStatus.paid);
        verify(inventoryService).recordSale(5L, 2, 1L, 1L, null);
    }

    @Test
    void updateStatusRejectsPaidWhenOrderTotalIsNotPositive(){
        Payment payment = pendingPayment("0.00");
        order.setDiscount(new BigDecimal("49.98"));
        order.setTotal(BigDecimal.ZERO);

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.updateStatus(10L, statusRequest(PaymentStatus.paid)))
            .isInstanceOf(InvalidPaymentAmountException.class)
            .hasMessage("Order total must be greater than zero");

        verify(paymentRepository, never()).save(any(Payment.class));
        verify(orderRepository, never()).save(any(Order.class));
        verifyNoInteractions(inventoryService, orderItemRepository);
    }

    @Test
    void updateStatusDoesNotRecordSaleTwiceWhenStockAlreadyApplied(){
        Payment payment = pendingPayment("49.98");
        order.setStockApplied(true);

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        paymentService.updateStatus(10L, statusRequest(PaymentStatus.paid));

        assertThat(order.isStockApplied()).isTrue();
        verifyNoInteractions(inventoryService, orderItemRepository);
    }

    @Test
    void updateStatusRestoresStockWhenRefunded(){
        Payment payment = pendingPayment("49.98");
        payment.setStatus(PaymentStatus.paid);
        order.setStatus(OrderStatus.paid);
        order.setStockApplied(true);

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderId(1L)).thenReturn(List.of(orderItem(5L, 2)));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse response = paymentService.updateStatus(10L, statusRequest(PaymentStatus.refunded));

        assertThat(response.getStatus()).isEqualTo(PaymentStatus.refunded);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.refunded);
        assertThat(order.isStockApplied()).isFalse();
        verify(inventoryService).recordReturn(5L, 2, 1L, 1L, InventoryReason.returned, "Payment refunded");
    }

    @Test
    void deleteRejectsNonAdminBeforeTouchingRepositories(){
        when(currentUserService.getCurrentCustomer()).thenReturn(customer);
        when(currentUserService.isAdmin(customer)).thenReturn(false);

        assertThatThrownBy(() -> paymentService.delete(10L))
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("Only administrators can delete payments");

        verifyNoInteractions(paymentRepository, orderRepository, orderItemRepository, inventoryService);
    }

    private Payment pendingPayment(String amount){
        Payment payment = new Payment();
        payment.setId(10L);
        payment.setOrder(order);
        payment.setMethod(PaymentMethod.card);
        payment.setAmount(new BigDecimal(amount));
        payment.setStatus(PaymentStatus.pending);
        return payment;
    }

    private Payment paidPayment(String amount){
        Payment payment = pendingPayment(amount);
        payment.setStatus(PaymentStatus.paid);
        payment.setTransectionRef("REF-10");
        return payment;
    }

    private PaymentStatusRequest statusRequest(PaymentStatus status){
        PaymentStatusRequest request = new PaymentStatusRequest();
        request.setStatus(status);
        return request;
    }

    private OrderItem orderItem(Long variantId, int quantity){
        OrderItem item = new OrderItem();
        item.setOrderId(1L);
        item.setVariantId(variantId);
        item.setQuantity(quantity);
        return item;
    }

    private PaymentRequest request(String amount){
        PaymentRequest request = new PaymentRequest();
        request.setOrderId(1L);
        request.setMethod(PaymentMethod.card);
        request.setAmount(new BigDecimal(amount));
        return request;
    }
}
