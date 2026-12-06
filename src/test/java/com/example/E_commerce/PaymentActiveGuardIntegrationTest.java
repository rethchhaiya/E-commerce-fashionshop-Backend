package com.example.E_commerce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.E_commerce.models.Category;
import com.example.E_commerce.models.Customer;
import com.example.E_commerce.models.Payment;
import com.example.E_commerce.models.PaymentMethod;
import com.example.E_commerce.models.PaymentStatus;
import com.example.E_commerce.models.Product;
import com.example.E_commerce.models.ProductVariant;
import com.example.E_commerce.models.Role;
import com.example.E_commerce.repository.CategoryRepository;
import com.example.E_commerce.repository.CustomerRepository;
import com.example.E_commerce.repository.InventoryTransactionRepository;
import com.example.E_commerce.repository.OrderRepository;
import com.example.E_commerce.repository.PaymentRepository;
import com.example.E_commerce.repository.ProductRepository;
import com.example.E_commerce.repository.ProductVariantRepository;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentActiveGuardIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProductVariantRepository productVariantRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private InventoryTransactionRepository inventoryTransactionRepository;

    private Customer user;
    private Customer admin;
    private Category category;
    private Product product;
    private ProductVariant variant;
    private final List<Long> orderIds = new ArrayList<>();

    @BeforeEach
    void setUp(){
        String suffix = Long.toString(System.nanoTime());

        user = createCustomer("active-user-" + suffix + "@test.local", Role.USER);
        admin = createCustomer("active-admin-" + suffix + "@test.local", Role.ADMIN);

        category = new Category();
        category.setName("Active Payment " + suffix);
        category.setSlug("active-payment-" + suffix);
        category = categoryRepository.save(category);

        product = new Product();
        product.setCategoryId(category.getId());
        product.setName("Active Payment Product");
        product.setDescription("One active payment guard");
        product.setIsActive(true);
        product.setCreatedAt(LocalDateTime.now());
        product = productRepository.save(product);

        variant = new ProductVariant();
        variant.setProductId(product.getId());
        variant.setSku("ACTIVE-" + suffix);
        variant.setVariantName("Default");
        variant.setPrice(new BigDecimal("19.99"));
        variant.setCost(new BigDecimal("9.50"));
        variant.setStockQuantity(100);
        variant.setIsActive(true);
        variant.setCreatedAt(LocalDateTime.now());
        variant = productVariantRepository.save(variant);
    }

    @AfterEach
    void cleanUp(){
        for(Long orderId : orderIds){
            inventoryTransactionRepository.deleteAll(
                inventoryTransactionRepository.findByOrderIdOrderByCreatedAtDesc(orderId));
            paymentRepository.deleteAll(paymentRepository.findByOrder_Id(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        orderIds.clear();

        if(variant != null){
            productVariantRepository.deleteById(variant.getId());
        }
        if(product != null){
            productRepository.deleteById(product.getId());
        }
        if(category != null){
            categoryRepository.deleteById(category.getId());
        }
        customerRepository.deleteById(user.getId());
        customerRepository.deleteById(admin.getId());
    }

    @Test
    void secondPendingPaymentReturns409AndLeavesOneRow() throws Exception {
        Long orderId = createOrder();
        createPayment(orderId);

        mockMvc.perform(post("/api/payment")
                .with(SecurityMockMvcRequestPostProcessors.user(user.getEmail()).roles("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId, "19.99")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("This order already has an active payment"));

        assertThat(activePayments(orderId)).hasSize(1);
        assertThat(paymentRepository.findByOrder_Id(orderId)).hasSize(1);
    }

    @Test
    void paymentAfterFailedPaymentSucceeds() throws Exception {
        Long orderId = createOrder();
        insertPayment(orderId, "19.99", PaymentStatus.failed);

        mockMvc.perform(post("/api/payment")
                .with(SecurityMockMvcRequestPostProcessors.user(user.getEmail()).roles("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId, "19.99")))
            .andExpect(status().isCreated());

        assertThat(paymentRepository.findByOrder_Id(orderId)).hasSize(2);
        assertThat(activePayments(orderId)).hasSize(1);
    }

    @Test
    void markingFailedPaymentPaidIsRejectedWhenAnotherActivePaymentExists() throws Exception {
        Long orderId = createOrder();
        createPayment(orderId);
        Long failedId = insertPayment(orderId, "19.99", PaymentStatus.failed);

        mockMvc.perform(patch("/api/payment/" + failedId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("This order already has an active payment"));

        assertThat(paymentRepository.findById(failedId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.failed);
        assertThat(activePayments(orderId)).hasSize(1);
    }

    @Test
    void concurrentCreateAllowsExactlyOneActivePayment() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try{
            for(int attempt = 0; attempt < 5; attempt++){
                Long orderId = createOrder();
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                Callable<Integer> create = () -> {
                    ready.countDown();
                    start.await();
                    MvcResult result = mockMvc.perform(post("/api/payment")
                            .with(SecurityMockMvcRequestPostProcessors.user(user.getEmail()).roles("USER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(paymentJson(orderId, "19.99")))
                        .andReturn();
                    return result.getResponse().getStatus();
                };

                Future<Integer> first = executor.submit(create);
                Future<Integer> second = executor.submit(create);

                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                start.countDown();

                List<Integer> statuses = List.of(
                    first.get(10, TimeUnit.SECONDS),
                    second.get(10, TimeUnit.SECONDS));

                assertThat(statuses).containsExactlyInAnyOrder(201, 409);
                assertThat(activePayments(orderId)).hasSize(1);
                assertThat(paymentRepository.findByOrder_Id(orderId)).hasSize(1);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void directRepositoryInsertOfSecondPendingPaymentFails() throws Exception {
        Long orderId = createOrder();
        insertPayment(orderId, "19.99", PaymentStatus.pending);

        Payment second = new Payment();
        second.setOrder(orderRepository.findById(orderId).orElseThrow());
        second.setMethod(PaymentMethod.card);
        second.setAmount(new BigDecimal("19.99"));
        second.setStatus(PaymentStatus.pending);

        assertThatThrownBy(() -> paymentRepository.saveAndFlush(second))
            .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(activePayments(orderId)).hasSize(1);
    }

    private Customer createCustomer(String email, Role role){
        Customer customer = new Customer();
        customer.setUserName("Active Payment " + role);
        customer.setEmail(email);
        customer.setPhone("012345678");
        customer.setPasswordHash("unused");
        customer.setCreatedAt(LocalDateTime.now());
        customer.setRole(role);
        return customerRepository.save(customer);
    }

    private Long createOrder() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/order")
                .with(SecurityMockMvcRequestPostProcessors.user(user.getEmail()).roles("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"customerId\":" + user.getId() + "," +
                    "\"shippingRecipientName\":\"Recipient\"," +
                    "\"shippingPhone\":\"012345678\"," +
                    "\"shippingAddressLine\":\"Street 1\"," +
                    "\"shippingCity\":\"Phnom Penh\"," +
                    "\"shippingProvince\":\"Phnom Penh\"," +
                    "\"items\":[{\"variantId\":" + variant.getId() + ",\"quantity\":1}]" +
                "}"))
            .andExpect(status().isCreated())
            .andReturn();

        Number orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        orderIds.add(orderId.longValue());
        return orderId.longValue();
    }

    private Long createPayment(Long orderId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/payment")
                .with(SecurityMockMvcRequestPostProcessors.user(user.getEmail()).roles("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId, "19.99")))
            .andExpect(status().isCreated())
            .andReturn();

        Number paymentId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        return paymentId.longValue();
    }

    private Long insertPayment(Long orderId, String amount, PaymentStatus status){
        Payment payment = new Payment();
        payment.setOrder(orderRepository.findById(orderId).orElseThrow());
        payment.setMethod(PaymentMethod.card);
        payment.setAmount(new BigDecimal(amount));
        payment.setStatus(status);
        return paymentRepository.saveAndFlush(payment).getId();
    }

    private List<Payment> activePayments(Long orderId){
        return paymentRepository.findByOrder_Id(orderId).stream()
            .filter(payment -> payment.getStatus() == PaymentStatus.pending
                               || payment.getStatus() == PaymentStatus.paid)
            .toList();
    }

    private String paymentJson(Long orderId, String amount){
        return "{" +
            "\"orderId\":" + orderId + "," +
            "\"method\":\"card\"," +
            "\"amount\":" + amount +
        "}";
    }
}
