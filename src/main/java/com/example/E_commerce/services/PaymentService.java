package com.example.E_commerce.services;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.E_commerce.dto.requests.PaymentRequest;
import com.example.E_commerce.dto.requests.PaymentStatusRequest;
import com.example.E_commerce.dto.responses.PaymentResponse;
import com.example.E_commerce.exception.InvalidOrderStateException;
import com.example.E_commerce.exception.InvalidPaymentAmountException;
import com.example.E_commerce.exception.InvalidPaymentStatusException;
import com.example.E_commerce.exception.ResourceNotFoundException;
import com.example.E_commerce.mappers.PaymentMapper;
import com.example.E_commerce.models.Customer;
import com.example.E_commerce.models.InventoryReason;
import com.example.E_commerce.models.Order;
import com.example.E_commerce.models.OrderItem;
import com.example.E_commerce.models.OrderStatus;
import com.example.E_commerce.models.Payment;
import com.example.E_commerce.models.PaymentMethod;
import com.example.E_commerce.models.PaymentStatus;
import com.example.E_commerce.repository.OrderItemRepository;
import com.example.E_commerce.repository.OrderRepository;
import com.example.E_commerce.repository.PaymentRepository;
import com.example.E_commerce.security.CurrentUserService;

@Service
public class PaymentService {

    private static final List<PaymentStatus> ACTIVE_PAYMENT_STATUSES =
        List.of(PaymentStatus.pending, PaymentStatus.paid);

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final InventoryService inventoryService;
    private final PaymentMapper paymentMapper;
    private final CurrentUserService currentUserService;

    public PaymentService(PaymentRepository paymentRepository, OrderRepository orderRepository, OrderItemRepository orderItemRepository, InventoryService inventoryService, PaymentMapper paymentMapper, CurrentUserService currentUserService){
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.inventoryService = inventoryService;
        this.paymentMapper = paymentMapper;
        this.currentUserService = currentUserService;
    }

    @Transactional
    public PaymentResponse create(PaymentRequest request){
        Order order = getAccessibleOrder(request.getOrderId());
        requirePendingOrder(order, "Payments can only be created for pending orders");
        validateAmount(order, request.getAmount());
        requireNoActivePayment(order.getId());

        Payment payment = new Payment();
        payment.setOrder(order);
        copyRequest(payment, request);
        payment.setStatus(PaymentStatus.pending);

        Payment saved = paymentRepository.save(payment);

        return paymentMapper.toResponse(saved);
    }

    public List<PaymentResponse> getAll(Long orderId){
        Customer current = currentUserService.getCurrentCustomer();

        if(orderId != null){
            getAccessibleOrder(orderId);
            return paymentRepository.findByOrder_Id(orderId).stream()
                                    .map(paymentMapper::toResponse).collect(Collectors.toList());
        }

        if(currentUserService.isAdmin(current)){
            return paymentRepository.findAll().stream()
                                    .map(paymentMapper::toResponse).collect(Collectors.toList());
        }

        List<Long> orderIds = orderRepository.findByCustomer_Id(current.getId()).stream()
                                            .map(Order::getId).collect(Collectors.toList());

        if(orderIds.isEmpty()){
            return List.of();
        }

        return paymentRepository.findByOrder_IdIn(orderIds).stream()
                                 .map(paymentMapper::toResponse).collect(Collectors.toList());
    }

    public PaymentResponse getById(Long id){
        return paymentMapper.toResponse(getAccessiblePayment(id));
    }

    @Transactional
    public PaymentResponse update(Long id, PaymentRequest request){
        Payment payment = getAccessiblePayment(id);

        if(payment.getStatus() != PaymentStatus.pending){
            // TODO: add an admin-only adjustment/void workflow for non-pending payments instead of updating them.
            throw new InvalidOrderStateException("Only pending payments can be updated");
        }

        if(payment.getMethod() == PaymentMethod.payway
                || (payment.getPaywayTranId() != null && !payment.getPaywayTranId().isBlank())){
            throw new InvalidOrderStateException("PayWay payments cannot be updated");
        }
        if(request.getMethod() == PaymentMethod.payway){
            throw new InvalidOrderStateException("PayWay payments can only be created through the PayWay endpoints");
        }

        Order order = getAccessibleOrder(request.getOrderId());
        requirePendingOrder(order, "Payments can only be updated for pending orders");

        boolean sameOrder = payment.getOrder().getId().equals(order.getId());
        boolean hasOtherActivePayment = sameOrder
            ? paymentRepository.existsByOrder_IdAndStatusInAndIdNot(order.getId(), ACTIVE_PAYMENT_STATUSES, payment.getId())
            : paymentRepository.existsByOrder_IdAndStatusIn(order.getId(), ACTIVE_PAYMENT_STATUSES);
        if(hasOtherActivePayment){
            throw new InvalidOrderStateException("This order already has an active payment");
        }

        validateAmount(order, request.getAmount());

        payment.setOrder(order);
        copyRequest(payment, request);

        Payment saved = paymentRepository.save(payment);

        return paymentMapper.toResponse(saved);
    }

    @Transactional
    public void delete(Long id){
        requireAdmin();
        Payment payment = getAccessiblePayment(id);

        // TODO: add a void/audit workflow for non-pending payments instead of deleting them.
        if(payment.getStatus() != PaymentStatus.pending){
            throw new InvalidOrderStateException("Only pending payments can be deleted");
        }

        paymentRepository.delete(payment);
    }

    @Transactional
    public PaymentResponse updateStatus(Long id, PaymentStatusRequest request){
        Payment payment = getAccessiblePayment(id);
        Order order = getAccessibleOrderForUpdate(payment.getOrder().getId());
        Customer currentCustomer = currentUserService.getCurrentCustomer();

        return applyStatus(payment, order, request.getStatus(), request.getTransectionRef(), currentCustomer.getId());
    }

    public PaymentResponse applyStatus(Payment payment, Order order, PaymentStatus next, String transectionRef, Long createdBy){
        PaymentStatus current = payment.getStatus();

        if(next == PaymentStatus.paid && current != PaymentStatus.paid){
            requirePendingOrder(order, "Payment can only be marked paid while the order is pending");
        }

        if(!isValidTransition(current, next)){
            throw new InvalidPaymentStatusException("Cannot change payment status from " + current + " to " + next);
        }

        if(next == PaymentStatus.paid && current == PaymentStatus.failed
            && paymentRepository.existsByOrder_IdAndStatusInAndIdNot(
                order.getId(), ACTIVE_PAYMENT_STATUSES, payment.getId())){
            throw new InvalidOrderStateException("This order already has an active payment");
        }

        if(next == PaymentStatus.paid && current != PaymentStatus.paid){
            validateAmount(order, payment.getAmount());
            applyStockOnPaid(order, createdBy);
            payment.setPaidAt(LocalDateTime.now());
        } else if(next == PaymentStatus.refunded && current != PaymentStatus.refunded){
            restoreStockOnRefund(order, createdBy);
        }

        payment.setStatus(next);

        if(transectionRef != null){
            payment.setTransectionRef(transectionRef);
        }

        syncOrderStatus(order, next);

        Payment saved = paymentRepository.save(payment);

        return paymentMapper.toResponse(saved);
    }

    public void requireNoActivePayment(Long orderId){
        if(paymentRepository.existsByOrder_IdAndStatusIn(orderId, ACTIVE_PAYMENT_STATUSES)){
            throw new InvalidOrderStateException("This order already has an active payment");
        }
    }

    public Order requireAccessibleOrder(Long orderId){
        return getAccessibleOrder(orderId);
    }

    public Payment requireAccessiblePayment(Long id){
        return getAccessiblePayment(id);
    }

    private void syncOrderStatus(Order order, PaymentStatus status){
        OrderStatus current = order.getStatus();

        OrderStatus next = switch(status){
            case paid -> current == OrderStatus.pending || current == OrderStatus.cancelled ? OrderStatus.paid : null;
            case failed -> current == OrderStatus.pending ? OrderStatus.cancelled : null;
            case refunded -> current == OrderStatus.paid || current == OrderStatus.shipped || current == OrderStatus.delivered ? OrderStatus.refunded : null;
            case pending -> null;
        };

        if(next != null){
            order.setStatus(next);
            order.setUpdatedAt(LocalDateTime.now());
            orderRepository.save(order);
        }
    }

    private void applyStockOnPaid(Order order, Long createdBy){
        if(order.isStockApplied()){
            return;
        }

        for(OrderItem item : orderItemRepository.findByOrderId(order.getId())){
            inventoryService.recordSale(item.getVariantId(), item.getQuantity(), order.getId(), createdBy, null);
        }

        order.setStockApplied(true);
    }

    private void restoreStockOnRefund(Order order, Long createdBy){
        if(!order.isStockApplied()){
            return;
        }

        for(OrderItem item : orderItemRepository.findByOrderId(order.getId())){
            inventoryService.recordReturn(item.getVariantId(), item.getQuantity(), order.getId(), createdBy,
                                          InventoryReason.returned, "Payment refunded");
        }

        order.setStockApplied(false);
    }

    private boolean isValidTransition(PaymentStatus current, PaymentStatus next){
        if(current == next){
            return true;
        }

        return switch(current){
            case pending -> next == PaymentStatus.paid || next == PaymentStatus.failed;
            case failed -> next == PaymentStatus.paid;
            case paid -> next == PaymentStatus.refunded;
            case refunded -> false;
        };
    }

    private void validateAmount(Order order, BigDecimal amount){
        if(order.getSubtotal() != null && order.getSubtotal().compareTo(BigDecimal.ZERO) > 0
            && (order.getTotal() == null || order.getTotal().compareTo(BigDecimal.ZERO) <= 0)){
            throw new InvalidPaymentAmountException("Order total must be greater than zero");
        }

        if(amount == null || amount.compareTo(order.getTotal()) != 0){
            throw new InvalidPaymentAmountException(
                "Payment amount must equal the order total: expected " + order.getTotal().toPlainString()
                + ", got " + (amount == null ? "null" : amount.toPlainString()));
        }
    }

    private void requirePendingOrder(Order order, String message){
        if(order.getStatus() != OrderStatus.pending){
            throw new InvalidOrderStateException(message);
        }
    }

    private void requireAdmin(){
        Customer current = currentUserService.getCurrentCustomer();

        if(!currentUserService.isAdmin(current)){
            throw new AccessDeniedException("Only administrators can delete payments");
        }
    }

    private void copyRequest(Payment payment, PaymentRequest request){
        payment.setMethod(request.getMethod());
        payment.setAmount(request.getAmount());
        payment.setTransectionRef(request.getTransectionRef());
    }

    private Order getAccessibleOrder(Long orderId){
        Order order = orderRepository.findById(orderId)
                                     .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        Customer current = currentUserService.getCurrentCustomer();

        if(!currentUserService.isAdmin(current) && !current.getId().equals(order.getCustomer().getId())){
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        }

        return order;
    }

    private Order getAccessibleOrderForUpdate(Long orderId){
        Order order = orderRepository.findByIdForUpdate(orderId)
                                     .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        Customer current = currentUserService.getCurrentCustomer();

        if(!currentUserService.isAdmin(current) && !current.getId().equals(order.getCustomer().getId())){
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        }

        return order;
    }

    private Payment getAccessiblePayment(Long id){
        Payment payment = paymentRepository.findById(id)
                                           .orElseThrow(() -> new ResourceNotFoundException("Payment not found with id: " + id));

        getAccessibleOrder(payment.getOrder().getId());

        return payment;
    }
}
