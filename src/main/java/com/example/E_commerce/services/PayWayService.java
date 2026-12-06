package com.example.E_commerce.services;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.example.E_commerce.dto.requests.PayWayCallbackRequest;
import com.example.E_commerce.dto.requests.PayWayQrCallbackRequest;
import com.example.E_commerce.dto.responses.PayWayCheckoutResponse;
import com.example.E_commerce.dto.responses.PayWayQrResponse;
import com.example.E_commerce.dto.responses.PaymentResponse;
import com.example.E_commerce.exception.InvalidOrderRequestException;
import com.example.E_commerce.exception.InvalidOrderStateException;
import com.example.E_commerce.exception.InvalidPaymentAmountException;
import com.example.E_commerce.exception.InvalidPaymentStatusException;
import com.example.E_commerce.exception.PayWayException;
import com.example.E_commerce.exception.ResourceNotFoundException;
import com.example.E_commerce.mappers.PaymentMapper;
import com.example.E_commerce.models.Order;
import com.example.E_commerce.models.OrderStatus;
import com.example.E_commerce.models.Payment;
import com.example.E_commerce.models.PaymentMethod;
import com.example.E_commerce.models.PaymentStatus;
import com.example.E_commerce.payway.PayWayClient;
import com.example.E_commerce.payway.PayWayProperties;
import com.example.E_commerce.payway.dto.PayWayCheckTransactionResponse;
import com.example.E_commerce.payway.dto.PayWayGenerateQrResponse;
import com.example.E_commerce.repository.OrderRepository;
import com.example.E_commerce.repository.PaymentRepository;

@Service
public class PayWayService {

    private static final Logger log = LoggerFactory.getLogger(PayWayService.class);

    private final PayWayProperties properties;
    private final PayWayClient client;
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final PaymentService paymentService;
    private final PaymentMapper paymentMapper;

    public PayWayService(PayWayProperties properties, PayWayClient client, PaymentRepository paymentRepository,
                         OrderRepository orderRepository, PaymentService paymentService, PaymentMapper paymentMapper){
        this.properties = properties;
        this.client = client;
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.paymentService = paymentService;
        this.paymentMapper = paymentMapper;
    }

    @Transactional
    public PayWayCheckoutResponse createCheckout(Long orderId){
        requireConfigured();

        Order order = paymentService.requireAccessibleOrder(orderId);

        if(order.getStatus() != OrderStatus.pending){
            throw new InvalidOrderRequestException("Order is not payable in status: " + order.getStatus());
        }

        Payment payment = findReusablePayment(orderId).orElseGet(() -> {
            paymentService.requireNoActivePayment(orderId);
            return createPayment(order);
        });

        if(payment.getAmount().compareTo(order.getTotal()) != 0){
            throw new InvalidPaymentAmountException(
                "Payment amount must equal the order total: expected " + order.getTotal().toPlainString()
                + ", got " + payment.getAmount().toPlainString());
        }

        Map<String,String> formFields = client.buildCheckoutForm(
            payment.getPaywayTranId(), payment.getAmount(), order.getCustomer(), payment.getId());

        return new PayWayCheckoutResponse(
            payment.getId(),
            payment.getPaywayTranId(),
            payment.getAmount(),
            properties.getCurrency(),
            "POST",
            client.purchaseUrl(),
            client.scriptUrl(),
            properties.getReturnUrl(),
            formFields);
    }

    @Transactional
    public PayWayQrResponse createQr(Long orderId){
        requireConfigured();

        Order order = paymentService.requireAccessibleOrder(orderId);

        if(order.getStatus() != OrderStatus.pending){
            throw new InvalidOrderRequestException("Order is not payable in status: " + order.getStatus());
        }

        LocalDateTime now = LocalDateTime.now();
        Optional<Payment> reusable = findReusableQrPayment(orderId, now);

        if(reusable.isPresent()){
            Payment existing = reusable.get();
            validateAmount(order, existing.getAmount());
            return toQrResponse(existing);
        }

        paymentService.requireNoActivePayment(orderId);
        Payment payment = createPayment(order);
        validateAmount(order, payment.getAmount());

        Map<String,Object> request = client.buildQrRequest(
            payment.getPaywayTranId(), payment.getAmount(), order.getCustomer(), payment.getId());

        PayWayGenerateQrResponse response = client.generateQr(request);
        validateQrResponse(payment, response);

        payment.setPaywayQrString(response.qrString());
        payment.setPaywayQrImage(response.qrImage());
        payment.setPaywayQrDeeplink(response.abapayDeeplink());
        payment.setPaywayQrAppStore(response.appStore());
        payment.setPaywayQrPlayStore(response.playStore());
        payment.setPaywayQrExpiresAt(now.plusMinutes(qrLifetimeMinutes()));

        Payment saved = paymentRepository.save(payment);

        return toQrResponse(saved);
    }

    @Transactional
    public PaymentResponse verify(Long paymentId){
        requireConfigured();

        Payment payment = paymentService.requireAccessiblePayment(paymentId);

        return reconcile(payment);
    }

    @Transactional
    public void handleCallback(PayWayCallbackRequest request){
        requireConfigured();

        if(request == null || !StringUtils.hasText(request.getTranId())){
            throw new PayWayException("PayWay callback is missing tran_id");
        }

        Optional<Payment> payment = paymentRepository.findByPaywayTranId(request.getTranId());

        if(payment.isEmpty()){
            log.warn("Ignoring PayWay callback for unknown tran_id {}", request.getTranId());
            return;
        }

        reconcile(payment.get());
    }

    @Transactional
    public void handleQrCallback(PayWayQrCallbackRequest request, Long paymentId){
        requireConfigured();

        Payment payment = resolveQrCallbackPayment(request, paymentId);

        if(payment == null){
            log.warn("Ignoring PayWay QR callback for unknown payment (paymentId={}, merchantRef={})",
                     paymentId, request == null ? null : request.getMerchantRef());
            return;
        }

        reconcile(payment);
    }

    private Payment resolveQrCallbackPayment(PayWayQrCallbackRequest request, Long paymentId){
        Long id = paymentId;

        if(id == null && request != null && StringUtils.hasText(request.getReturnParams())){
            id = parseLong(request.getReturnParams());
        }

        if(id != null){
            Optional<Payment> byId = paymentRepository.findById(id);

            if(byId.isPresent()){
                return byId.get();
            }
        }

        if(request != null){
            if(StringUtils.hasText(request.getMerchantRef())){
                Optional<Payment> byReference = paymentRepository.findByPaywayTranId(request.getMerchantRef());

                if(byReference.isPresent()){
                    return byReference.get();
                }
            }

            if(StringUtils.hasText(request.getTransactionId())){
                return paymentRepository.findByPaywayTranId(request.getTransactionId()).orElse(null);
            }
        }

        return null;
    }

    private static Long parseLong(String value){
        try {
            return Long.valueOf(value.trim());
        } catch(NumberFormatException exception){
            return null;
        }
    }

    private PaymentResponse reconcile(Payment payment){
        if(!StringUtils.hasText(payment.getPaywayTranId())){
            throw new PayWayException("Payment has no PayWay transaction id");
        }

        PayWayCheckTransactionResponse response = client.checkTransaction(payment.getPaywayTranId());
        String code = response.status() == null ? null : response.status().code();

        if("6".equals(code)){
            return paymentMapper.toResponse(payment);
        }

        if(!"00".equals(code) && !"0".equals(code)){
            String message = response.status() == null ? "unknown error" : response.status().message();
            throw new PayWayException("PayWay check transaction failed: " + message);
        }

        PayWayCheckTransactionResponse.PayWayTransactionData data = response.data();

        if(data == null){
            return paymentMapper.toResponse(payment);
        }

        if(StringUtils.hasText(data.paymentStatus())){
            payment.setPaywayStatus(data.paymentStatus());
        }

        if(StringUtils.hasText(data.apv())){
            payment.setPaywayApv(data.apv());
        }

        PaymentStatus next = mapStatus(data.paymentStatusCode());

        if(next == null){
            return paymentMapper.toResponse(payment);
        }

        if(next == PaymentStatus.paid && payment.getStatus() != PaymentStatus.paid){
            BigDecimal paid = data.originalAmount() != null ? data.originalAmount() : data.totalAmount();

            if(paid == null || paid.compareTo(payment.getAmount()) != 0){
                throw new InvalidPaymentAmountException(
                    "PayWay amount does not match the payment: expected " + payment.getAmount().toPlainString()
                    + ", got " + (paid == null ? "null" : paid.toPlainString()));
            }
        }

        Order order = orderRepository.findByIdForUpdate(payment.getOrder().getId())
                                     .orElseThrow(() -> new ResourceNotFoundException(
                                         "Order not found with id: " + payment.getOrder().getId()));

        String reference = StringUtils.hasText(data.apv()) ? data.apv() : payment.getPaywayTranId();

        try{
            return paymentService.applyStatus(payment, order, next, reference, order.getCustomer().getId());
        }catch(InvalidPaymentStatusException exception){
            log.warn("Ignoring PayWay status {} for payment {} in state {}",
                     data.paymentStatus(), payment.getId(), payment.getStatus());
            return paymentMapper.toResponse(payment);
        }catch(InvalidOrderStateException exception){
            log.warn("Ignoring PayWay status {} for payment {} because order {} is not payable: {}",
                     data.paymentStatus(), payment.getId(), order.getId(), exception.getMessage());
            return paymentMapper.toResponse(payment);
        }
    }

    private PaymentStatus mapStatus(Integer code){
        if(code == null){
            return null;
        }

        return switch(code){
            case 0 -> PaymentStatus.paid;
            case 2 -> null;
            case 3 -> PaymentStatus.failed;
            case 4 -> PaymentStatus.refunded;
            case 7 -> PaymentStatus.failed;
            default -> throw new PayWayException("Unhandled PayWay payment status code: " + code);
        };
    }

    private Optional<Payment> findReusablePayment(Long orderId){
        List<Payment> payments = paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            orderId, PaymentMethod.payway, PaymentStatus.pending);

        return payments.stream()
                       .filter(payment -> StringUtils.hasText(payment.getPaywayTranId()))
                       .findFirst();
    }

    private Optional<Payment> findReusableQrPayment(Long orderId, LocalDateTime now){
        return paymentRepository.findByOrder_IdAndMethodAndStatusOrderByIdDesc(
            orderId, PaymentMethod.payway, PaymentStatus.pending)
            .stream()
            .filter(payment -> StringUtils.hasText(payment.getPaywayQrString()))
            .filter(payment -> payment.getPaywayQrExpiresAt() != null && payment.getPaywayQrExpiresAt().isAfter(now))
            .findFirst();
    }

    private PayWayQrResponse toQrResponse(Payment payment){
        return new PayWayQrResponse(
            payment.getId(),
            payment.getPaywayTranId(),
            payment.getAmount(),
            properties.getCurrency(),
            payment.getPaywayQrString(),
            payment.getPaywayQrImage(),
            payment.getPaywayQrDeeplink(),
            payment.getPaywayQrAppStore(),
            payment.getPaywayQrPlayStore(),
            payment.getPaywayQrExpiresAt());
    }

    private void validateAmount(Order order, BigDecimal amount){
        if(amount == null || amount.compareTo(order.getTotal()) != 0){
            throw new InvalidPaymentAmountException(
                "Payment amount must equal the order total: expected " + order.getTotal().toPlainString()
                + ", got " + (amount == null ? "null" : amount.toPlainString()));
        }
    }

    private void validateQrResponse(Payment payment, PayWayGenerateQrResponse response){
        if(!StringUtils.hasText(response.qrString())){
            throw new PayWayException("PayWay QR response is missing qrString");
        }

        if(response.amount() != null && response.amount().compareTo(payment.getAmount()) != 0){
            throw new InvalidPaymentAmountException(
                "PayWay QR amount does not match the payment: expected " + payment.getAmount().toPlainString()
                + ", got " + response.amount().toPlainString());
        }

        if(StringUtils.hasText(response.currency()) && !response.currency().equalsIgnoreCase(properties.getCurrency())){
            throw new PayWayException("PayWay QR currency does not match: expected " + properties.getCurrency()
                                      + ", got " + response.currency());
        }
    }

    private int qrLifetimeMinutes(){
        return Math.max(3, properties.getLifetimeMinutes());
    }

    private Payment createPayment(Order order){
        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setMethod(PaymentMethod.payway);
        payment.setAmount(order.getTotal());
        payment.setStatus(PaymentStatus.pending);
        payment.setPaywayTranId(newTranId());

        return paymentRepository.save(payment);
    }

    private String newTranId(){
        String value = "PW" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        return value.substring(0, 20);
    }

    private void requireConfigured(){
        if(!StringUtils.hasText(properties.getMerchantId()) || !StringUtils.hasText(properties.getApiKey())){
            throw new PayWayException("PayWay is not configured: set PAYWAY_MERCHANT_ID and PAYWAY_API_KEY");
        }
    }
}
