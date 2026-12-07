package com.example.E_commerce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import com.example.E_commerce.models.Category;
import com.example.E_commerce.models.Customer;
import com.example.E_commerce.models.InventoryReason;
import com.example.E_commerce.models.InventoryTransaction;
import com.example.E_commerce.models.Order;
import com.example.E_commerce.models.OrderStatus;
import com.example.E_commerce.models.Payment;
import com.example.E_commerce.models.PaymentMethod;
import com.example.E_commerce.models.PaymentStatus;
import com.example.E_commerce.models.Product;
import com.example.E_commerce.models.ProductVariant;
import com.example.E_commerce.models.Role;
import com.example.E_commerce.models.Shipment;
import com.example.E_commerce.models.ShipmentStatus;
import com.example.E_commerce.repository.CategoryRepository;
import com.example.E_commerce.repository.CustomerRepository;
import com.example.E_commerce.repository.InventoryTransactionRepository;
import com.example.E_commerce.repository.OrderItemRepository;
import com.example.E_commerce.repository.OrderRepository;
import com.example.E_commerce.repository.PaymentRepository;
import com.example.E_commerce.repository.ProductRepository;
import com.example.E_commerce.repository.ProductVariantRepository;
import com.example.E_commerce.repository.ShipmentRepository;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerRepository customerReposity;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProductVariantRepository productVariantRepository;

    @Autowired
    private InventoryTransactionRepository inventoryTransactionRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderItemRepository orderItemRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private ShipmentRepository shipmentRepository;

    private Customer user;
    private Customer other;
    private Customer admin;

    @BeforeEach
    void setUp(){
        user = createCustomer("user@test.local", Role.USER);
        other = createCustomer("other@test.local", Role.USER);
        admin = createCustomer("admin@test.local", Role.ADMIN);
    }

    @Test
    void publicCatalogReadsAreAnonymous() throws Exception {
        mockMvc.perform(get("/api/product")).andExpect(status().isOk());
        mockMvc.perform(get("/api/category")).andExpect(status().isOk());
    }

    @Test
    void protectedEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/customer")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/address")).andExpect(status().isUnauthorized());
    }

    @Test
    void registerReturnsCustomerAndUsableToken() throws Exception {
        String body = "{" +
            "\"userName\":\"New User\"," +
            "\"email\":\"new@test.local\"," +
            "\"phone\":\"012345678\"," +
            "\"password\":\"password123\"" +
        "}";

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.customerResponse.email").value("new@test.local"))
            .andExpect(jsonPath("$.customerResponse.role").value("USER"))
            .andExpect(jsonPath("$.tokenResponse.token").isNotEmpty())
            .andExpect(jsonPath("$.tokenResponse.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.tokenResponse.expiresIn").isNumber())
            .andReturn();

        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.tokenResponse.token");

        mockMvc.perform(get("/api/customer/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("new@test.local"))
            .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCannotListAllCustomers() throws Exception {
        mockMvc.perform(get("/api/customer")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCanReadOwnProfileButNotOthers() throws Exception {
        mockMvc.perform(get("/api/customer/me"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("user@test.local"))
            .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(get("/api/customer/" + other.getId())).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCannotWriteCatalog() throws Exception {
        mockMvc.perform(post("/api/category")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Test\",\"slug\":\"test\"}"))
            .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCanCreateOwnAddressButNotForAnotherCustomer() throws Exception {
        mockMvc.perform(post("/api/address")
                .contentType(MediaType.APPLICATION_JSON)
                .content(addressJson(user.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.customerId").value(user.getId()));

        mockMvc.perform(post("/api/address")
                .contentType(MediaType.APPLICATION_JSON)
                .content(addressJson(other.getId())))
            .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminCanListCustomers() throws Exception {
        mockMvc.perform(get("/api/customer")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminSeesCustomerDetailsOnOrders() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderJson(user.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.customerId").value(user.getId()))
            .andExpect(jsonPath("$.customer.id").value(user.getId()))
            .andExpect(jsonPath("$.customer.userName").value("Test USER"))
            .andExpect(jsonPath("$.customer.email").value("user@test.local"))
            .andReturn();

        Number orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/order/" + orderId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.customer.email").value("user@test.local"));
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminListsOrdersWithCustomerDetails() throws Exception {
        mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderJson(user.getId())))
            .andExpect(status().isCreated());

        mockMvc.perform(get("/api/order").param("customerId", String.valueOf(user.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].customer.id").value(user.getId()))
            .andExpect(jsonPath("$[0].customer.userName").value("Test USER"))
            .andExpect(jsonPath("$[0].customer.email").value("user@test.local"));
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userSeesOwnCustomerDetailsOnOrder() throws Exception {
        mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderJson(user.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.customer.id").value(user.getId()))
            .andExpect(jsonPath("$.customer.email").value("user@test.local"));
    }

    @Test
    void userCannotSeeAnotherCustomersOrder() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/order")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderJson(other.getId())))
            .andExpect(status().isCreated())
            .andReturn();

        Number orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/order/" + orderId)
                .with(SecurityMockMvcRequestPostProcessors.user("user@test.local").roles("USER")))
            .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void creatingOrderDoesNotDecreaseStockUntilPaymentIsPaid() throws Exception {
        ProductVariant variant = createVariant(10);

        MvcResult created = mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderWithItemsJson(user.getId(), variant.getId(), 3)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtotal").value(59.97))
                .andExpect(jsonPath("$.discount").value(0.00))
                .andExpect(jsonPath("$.total").value(59.97))
                .andReturn();

        Number orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/order/" + orderId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].variantId").value(variant.getId()))
            .andExpect(jsonPath("$.items[0].sku").value(variant.getSku()))
            .andExpect(jsonPath("$.items[0].productName").value("Cotton T-Shirt"))
            .andExpect(jsonPath("$.items[0].variantName").value("Black / Medium"))
            .andExpect(jsonPath("$.items[0].quantity").value(3))
            .andExpect(jsonPath("$.items[0].unitPrice").value(19.99))
            .andExpect(jsonPath("$.items[0].unitCost").doesNotExist())
            .andExpect(jsonPath("$.items[0].subtotal").value(59.97));

        MvcResult paymentCreated = mockMvc.perform(post("/api/payment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId.longValue(), "59.97")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("pending"))
            .andReturn();

        Number paymentId = JsonPath.read(paymentCreated.getResponse().getContentAsString(), "$.id");

        ProductVariant afterPaymentCreated = productVariantRepository.findById(variant.getId()).orElseThrow();
        assertThat(afterPaymentCreated.getStockQuantity()).isEqualTo(10);
        assertThat(inventoryTransactionRepository.findByOrderIdOrderByCreatedAtDesc(orderId.longValue())).isEmpty();

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("paid"));

        ProductVariant afterPaid = productVariantRepository.findById(variant.getId()).orElseThrow();
        assertThat(afterPaid.getStockQuantity()).isEqualTo(7);

        List<InventoryTransaction> transactions = inventoryTransactionRepository.findByOrderIdOrderByCreatedAtDesc(orderId.longValue());
        assertThat(transactions).hasSize(1);

        InventoryTransaction transaction = transactions.get(0);
        assertThat(transaction.getVariantId()).isEqualTo(variant.getId());
        assertThat(transaction.getChangeQty()).isEqualTo(-3);
        assertThat(transaction.getReason()).isEqualTo(InventoryReason.sale);
        assertThat(transaction.getCreatedBy()).isEqualTo(admin.getId());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void creatingOrderWithItemsRejectsInsufficientStock() throws Exception {
        ProductVariant variant = createVariant(2);

        mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderWithItemsJson(user.getId(), variant.getId(), 3)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value(containsString("Insufficient stock")));

        ProductVariant unchanged = productVariantRepository.findById(variant.getId()).orElseThrow();
        assertThat(unchanged.getStockQuantity()).isEqualTo(2);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void orderCreationIgnoresClientDiscount() throws Exception {
        ProductVariant variant = createVariant(10);

        mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"customerId\":" + user.getId() + "," +
                    "\"shippingRecipientName\":\"Recipient\"," +
                    "\"shippingPhone\":\"012345678\"," +
                    "\"shippingAddressLine\":\"Street 1\"," +
                    "\"shippingCity\":\"Phnom Penh\"," +
                    "\"shippingProvince\":\"Phnom Penh\"," +
                    "\"discount\":59.97," +
                    "\"items\":[{\"variantId\":" + variant.getId() + ",\"quantity\":3}]" +
                "}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.subtotal").value(59.97))
            .andExpect(jsonPath("$.discount").value(0))
            .andExpect(jsonPath("$.total").value(59.97));
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void cartConversionIgnoresClientDiscount() throws Exception {
        ProductVariant variant = createVariant(10);

        MvcResult cartCreated = mockMvc.perform(post("/api/cart")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":" + user.getId() + "}"))
            .andExpect(status().isCreated())
            .andReturn();

        Number cartId = JsonPath.read(cartCreated.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(post("/api/cart-items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"cartId\":" + cartId.longValue() + "," +
                    "\"variantId\":" + variant.getId() + "," +
                    "\"quantity\":3" +
                "}"))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/cart/" + cartId.longValue() + "/convert")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"shippingRecipientName\":\"Recipient\"," +
                    "\"shippingPhone\":\"012345678\"," +
                    "\"shippingAddressLine\":\"Street 1\"," +
                    "\"shippingCity\":\"Phnom Penh\"," +
                    "\"shippingProvince\":\"Phnom Penh\"," +
                    "\"discount\":59.97" +
                "}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.subtotal").value(59.97))
            .andExpect(jsonPath("$.discount").value(0))
            .andExpect(jsonPath("$.total").value(59.97));
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"paid", "shipped", "delivered", "cancelled", "refunded"})
    @WithMockUser(username = "user@test.local", roles = "USER")
    void rejectsOrderUpdateWhenOrderIsNotPending(OrderStatus status) throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);

        Order before = orderRepository.findById(orderId).orElseThrow();
        Long shippingAddressId = before.getShippingAddressId();
        String recipient = before.getShippingRecipientName();
        String phone = before.getShippingPhone();
        String addressLine = before.getShippingAddressLine();
        String city = before.getShippingCity();
        String province = before.getShippingProvince();
        BigDecimal total = before.getTotal();
        BigDecimal discount = before.getDiscount();

        setOrderStatus(orderId, status);

        mockMvc.perform(put("/api/order/" + orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderUpdateJson(user.getId(), "Changed Recipient", "999999999",
                    "Changed Street", "Changed City", "Changed Province")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Orders can only be updated while the order is pending"));

        Order after = orderRepository.findById(orderId).orElseThrow();
        assertThat(after.getShippingAddressId()).isEqualTo(shippingAddressId);
        assertThat(after.getShippingRecipientName()).isEqualTo(recipient);
        assertThat(after.getShippingPhone()).isEqualTo(phone);
        assertThat(after.getShippingAddressLine()).isEqualTo(addressLine);
        assertThat(after.getShippingCity()).isEqualTo(city);
        assertThat(after.getShippingProvince()).isEqualTo(province);
        assertThat(after.getTotal()).isEqualByComparingTo(total);
        assertThat(after.getDiscount()).isEqualByComparingTo(discount);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void paidOrderCannotBeUpdatedWithChangedShipping() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk());

        Order before = orderRepository.findById(orderId).orElseThrow();
        String recipient = before.getShippingRecipientName();
        String addressLine = before.getShippingAddressLine();
        BigDecimal total = before.getTotal();
        BigDecimal discount = before.getDiscount();

        mockMvc.perform(put("/api/order/" + orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderUpdateJson(user.getId(), "Changed Recipient", "999999999",
                    "Changed Street", "Changed City", "Changed Province")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Orders can only be updated while the order is pending"));

        Order after = orderRepository.findById(orderId).orElseThrow();
        assertThat(after.getShippingRecipientName()).isEqualTo(recipient);
        assertThat(after.getShippingAddressLine()).isEqualTo(addressLine);
        assertThat(after.getTotal()).isEqualByComparingTo(total);
        assertThat(after.getDiscount()).isEqualByComparingTo(discount);
        assertThat(after.getStatus()).isEqualTo(OrderStatus.paid);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getAmount()).isEqualByComparingTo("19.99");
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void pendingOrderCanStillBeUpdatedAndRecalculatesTotals() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 3);

        mockMvc.perform(put("/api/order/" + orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderUpdateJson(user.getId(), "Changed Recipient", "999999999",
                    "Changed Street", "Changed City", "Changed Province")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.shippingRecipientName").value("Changed Recipient"))
            .andExpect(jsonPath("$.shippingAddressLine").value("Changed Street"))
            .andExpect(jsonPath("$.subtotal").value(59.97))
            .andExpect(jsonPath("$.discount").value(0))
            .andExpect(jsonPath("$.total").value(59.97));

        Order after = orderRepository.findById(orderId).orElseThrow();
        assertThat(after.getShippingRecipientName()).isEqualTo("Changed Recipient");
        assertThat(after.getShippingAddressLine()).isEqualTo("Changed Street");
        assertThat(after.getSubtotal()).isEqualByComparingTo("59.97");
        assertThat(after.getDiscount()).isEqualByComparingTo("0");
        assertThat(after.getTotal()).isEqualByComparingTo("59.97");
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCannotUpdateAnotherCustomersOrder() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderFor(other, variant.getId(), 1);

        Order before = orderRepository.findById(orderId).orElseThrow();
        String recipient = before.getShippingRecipientName();
        BigDecimal total = before.getTotal();

        mockMvc.perform(put("/api/order/" + orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderUpdateJson(other.getId(), "Changed Recipient", "999999999",
                    "Changed Street", "Changed City", "Changed Province")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value(containsString("Order not found")));

        Order after = orderRepository.findById(orderId).orElseThrow();
        assertThat(after.getShippingRecipientName()).isEqualTo(recipient);
        assertThat(after.getTotal()).isEqualByComparingTo(total);
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminCannotUpdateNonPendingOrder() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        setOrderStatus(orderId, OrderStatus.paid);

        Order before = orderRepository.findById(orderId).orElseThrow();
        String recipient = before.getShippingRecipientName();
        BigDecimal total = before.getTotal();

        mockMvc.perform(put("/api/order/" + orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderUpdateJson(user.getId(), "Changed Recipient", "999999999",
                    "Changed Street", "Changed City", "Changed Province")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Orders can only be updated while the order is pending"));

        Order after = orderRepository.findById(orderId).orElseThrow();
        assertThat(after.getShippingRecipientName()).isEqualTo(recipient);
        assertThat(after.getTotal()).isEqualByComparingTo(total);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void orderUpdateIgnoresClientDiscount() throws Exception {
        ProductVariant variant = createVariant(10);

        MvcResult created = mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderWithItemsJson(user.getId(), variant.getId(), 3)))
            .andExpect(status().isCreated())
            .andReturn();

        Number orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(put("/api/order/" + orderId.longValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"customerId\":" + user.getId() + "," +
                    "\"shippingRecipientName\":\"Recipient\"," +
                    "\"shippingPhone\":\"012345678\"," +
                    "\"shippingAddressLine\":\"Street 2\"," +
                    "\"shippingCity\":\"Phnom Penh\"," +
                    "\"shippingProvince\":\"Phnom Penh\"," +
                    "\"discount\":5.00" +
                "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subtotal").value(59.97))
            .andExpect(jsonPath("$.discount").value(0))
            .andExpect(jsonPath("$.total").value(59.97));
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"paid", "shipped", "delivered", "cancelled", "refunded"})
    @WithMockUser(username = "user@test.local", roles = "USER")
    void rejectsOrderItemMutationsWhenOrderIsNotPending(OrderStatus status) throws Exception {
        ProductVariant variant = createVariant(20);
        Long orderId = createOrderWithItem(variant.getId(), 2);
        setOrderStatus(orderId, status);

        Long itemId = firstItemId(orderId);
        ProductVariant extra = createVariant(20);
        BigDecimal totalBefore = orderTotal(orderId);
        int itemCountBefore = orderItemRepository.findByOrderId(orderId).size();

        mockMvc.perform(post("/api/order-items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderItemJson(orderId, extra.getId(), 100)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Order items can only be modified while the order is pending"));

        mockMvc.perform(put("/api/order-items/" + itemId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderItemJson(orderId, variant.getId(), 5)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Order items can only be modified while the order is pending"));

        mockMvc.perform(delete("/api/order-items/" + itemId))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Order items can only be modified while the order is pending"));

        assertThat(orderTotal(orderId)).isEqualByComparingTo(totalBefore);
        assertThat(orderItemRepository.findByOrderId(orderId)).hasSize(itemCountBefore);
        assertThat(productVariantRepository.findById(extra.getId()).orElseThrow().getStockQuantity()).isEqualTo(20);
        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(20);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void rejectsMovingOrderItemBetweenPendingAndNonPendingOrders() throws Exception {
        ProductVariant sourceVariant = createVariant(20);
        Long sourceOrderId = createOrderWithItem(sourceVariant.getId(), 1);
        Long itemId = firstItemId(sourceOrderId);

        ProductVariant targetVariant = createVariant(20);
        Long targetOrderId = createOrderWithItem(targetVariant.getId(), 1);

        setOrderStatus(targetOrderId, OrderStatus.paid);

        mockMvc.perform(put("/api/order-items/" + itemId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderItemJson(targetOrderId, targetVariant.getId(), 1)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Order items can only be modified while the order is pending"));

        assertThat(orderItemRepository.findById(itemId).orElseThrow().getOrderId()).isEqualTo(sourceOrderId);

        setOrderStatus(sourceOrderId, OrderStatus.paid);
        setOrderStatus(targetOrderId, OrderStatus.pending);

        mockMvc.perform(put("/api/order-items/" + itemId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderItemJson(targetOrderId, targetVariant.getId(), 1)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Order items can only be modified while the order is pending"));

        assertThat(orderItemRepository.findById(itemId).orElseThrow().getOrderId()).isEqualTo(sourceOrderId);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void allowsOrderItemMutationsOnPendingOrderAndRecalculatesTotals() throws Exception {
        ProductVariant variant = createVariant(20);
        Long orderId = createOrderWithItem(variant.getId(), 1);

        ProductVariant extra = createVariant(20);

        MvcResult created = mockMvc.perform(post("/api/order-items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderItemJson(orderId, extra.getId(), 2)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.orderId").value(orderId))
            .andExpect(jsonPath("$.quantity").value(2))
            .andReturn();

        Number itemId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        assertThat(orderTotal(orderId)).isEqualByComparingTo("59.97");

        mockMvc.perform(put("/api/order-items/" + itemId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderItemJson(orderId, extra.getId(), 3)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.quantity").value(3));

        assertThat(orderTotal(orderId)).isEqualByComparingTo("79.96");

        mockMvc.perform(delete("/api/order-items/" + itemId))
            .andExpect(status().isOk());

        assertThat(orderTotal(orderId)).isEqualByComparingTo("19.99");
        assertThat(orderItemRepository.findByOrderId(orderId)).hasSize(1);
        assertThat(productVariantRepository.findById(extra.getId()).orElseThrow().getStockQuantity()).isEqualTo(20);
        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(20);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void cannotAddItemsToPaidOrderAfterPayment() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);

        MvcResult paymentCreated = mockMvc.perform(post("/api/payment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId, "19.99")))
            .andExpect(status().isCreated())
            .andReturn();

        Number paymentId = JsonPath.read(paymentCreated.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk());

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(99);
        BigDecimal totalBefore = orderTotal(orderId);

        ProductVariant extra = createVariant(50);

        mockMvc.perform(post("/api/order-items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderItemJson(orderId, extra.getId(), 100)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Order items can only be modified while the order is pending"));

        assertThat(productVariantRepository.findById(extra.getId()).orElseThrow().getStockQuantity()).isEqualTo(50);
        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(99);
        assertThat(orderTotal(orderId)).isEqualByComparingTo(totalBefore);
        assertThat(orderItemRepository.findByOrderId(orderId)).hasSize(1);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCannotDeleteOwnPendingPayment() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        mockMvc.perform(delete("/api/payment/" + paymentId))
            .andExpect(status().isForbidden());

        assertThat(paymentRepository.findById(paymentId)).isPresent();
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminCanDeletePendingPaymentWithoutChangingOrderOrStock() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        mockMvc.perform(delete("/api/payment/" + paymentId))
            .andExpect(status().isOk());

        assertThat(paymentRepository.findById(paymentId)).isEmpty();

        var order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.pending);
        assertThat(order.isStockApplied()).isFalse();
        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(10);
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"paid", "failed", "refunded"})
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminCannotDeleteNonPendingPayment(PaymentStatus status) throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        var payment = paymentRepository.findById(paymentId).orElseThrow();
        payment.setStatus(status);
        paymentRepository.saveAndFlush(payment);

        mockMvc.perform(delete("/api/payment/" + paymentId))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Only pending payments can be deleted"));

        assertThat(paymentRepository.findById(paymentId)).isPresent();
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.pending);
    }

    @Test
    void anonymousCannotDeletePayment() throws Exception {
        ProductVariant variant = createVariant(10);

        MvcResult orderCreated = mockMvc.perform(post("/api/order")
                .with(SecurityMockMvcRequestPostProcessors.user("user@test.local").roles("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderWithItemsJson(user.getId(), variant.getId(), 1)))
            .andExpect(status().isCreated())
            .andReturn();

        Number orderId = JsonPath.read(orderCreated.getResponse().getContentAsString(), "$.id");

        MvcResult paymentCreated = mockMvc.perform(post("/api/payment")
                .with(SecurityMockMvcRequestPostProcessors.user("user@test.local").roles("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId.longValue(), "19.99")))
            .andExpect(status().isCreated())
            .andReturn();

        Number paymentId = JsonPath.read(paymentCreated.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(delete("/api/payment/" + paymentId))
            .andExpect(status().isUnauthorized());

        assertThat(paymentRepository.findById(paymentId.longValue())).isPresent();
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void customerCannotDeletePaidPayment() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("paid"));

        mockMvc.perform(delete("/api/payment/" + paymentId))
            .andExpect(status().isForbidden());

        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.paid);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.paid);
        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(99);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void cannotUpdatePaidPayment() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk());

        Payment before = paymentRepository.findById(paymentId).orElseThrow();
        Long orderBefore = before.getOrder().getId();
        PaymentMethod methodBefore = before.getMethod();
        java.math.BigDecimal amountBefore = before.getAmount();
        String refBefore = before.getTransectionRef();

        mockMvc.perform(put("/api/payment/" + paymentId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentUpdateJson(orderId, "card", "1.00", "HACKED")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.error").value("Conflict"))
            .andExpect(jsonPath("$.message").value("Only pending payments can be updated"));

        Payment after = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(PaymentStatus.paid);
        assertThat(after.getOrder().getId()).isEqualTo(orderBefore);
        assertThat(after.getMethod()).isEqualTo(methodBefore);
        assertThat(after.getAmount()).isEqualByComparingTo(amountBefore);
        assertThat(after.getTransectionRef()).isEqualTo(refBefore);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void cannotUpdatePendingPayWayPayment() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);

        Payment payway = new Payment();
        payway.setOrder(orderRepository.findById(orderId).orElseThrow());
        payway.setMethod(PaymentMethod.payway);
        payway.setAmount(new BigDecimal("19.99"));
        payway.setStatus(PaymentStatus.pending);
        payway.setPaywayTranId("PWTEST12345678901234");
        payway.setTransectionRef("OLD-REF");
        Long paymentId = paymentRepository.saveAndFlush(payway).getId();

        mockMvc.perform(put("/api/payment/" + paymentId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentUpdateJson(orderId, "card", "19.99", "NEW-REF")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.error").value("Conflict"))
            .andExpect(jsonPath("$.message").value("PayWay payments cannot be updated"));

        Payment after = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(PaymentStatus.pending);
        assertThat(after.getMethod()).isEqualTo(PaymentMethod.payway);
        assertThat(after.getOrder().getId()).isEqualTo(orderId);
        assertThat(after.getAmount()).isEqualByComparingTo("19.99");
        assertThat(after.getTransectionRef()).isEqualTo("OLD-REF");
        assertThat(after.getPaywayTranId()).isEqualTo("PWTEST12345678901234");
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void pendingNonPayWayPaymentCanStillBeUpdated() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        mockMvc.perform(put("/api/payment/" + paymentId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentUpdateJson(orderId, "card", "19.99", "NEW-REF")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("pending"))
            .andExpect(jsonPath("$.method").value("card"))
            .andExpect(jsonPath("$.amount").value(19.99))
            .andExpect(jsonPath("$.transectionRef").value("NEW-REF"));

        Payment after = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(PaymentStatus.pending);
        assertThat(after.getMethod()).isEqualTo(PaymentMethod.card);
        assertThat(after.getOrder().getId()).isEqualTo(orderId);
        assertThat(after.getAmount()).isEqualByComparingTo("19.99");
        assertThat(after.getTransectionRef()).isEqualTo("NEW-REF");
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void refundedOrderCannotBePaidAgain() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = createPayment(orderId, "19.99");

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk());

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"refunded\"}"))
            .andExpect(status().isOk());

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(100);

        mockMvc.perform(post("/api/payment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId, "19.99")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Payments can only be created for pending orders"));

        Long secondPaymentId = insertPendingPayment(orderId, "19.99");

        mockMvc.perform(patch("/api/payment/" + secondPaymentId + "/status")
                .with(SecurityMockMvcRequestPostProcessors.user("admin@test.local").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Payment can only be marked paid while the order is pending"));

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(100);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.refunded);
        assertThat(paymentRepository.findById(secondPaymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.pending);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"shipped", "delivered"})
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void cannotMarkPaymentPaidForShippedOrDeliveredOrder(OrderStatus status) throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = insertPendingPayment(orderId, "19.99");

        setOrderStatus(orderId, status);

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Payment can only be marked paid while the order is pending"));

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(100);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(status);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.pending);
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void cannotMarkAnotherPaymentPaidForAlreadyPaidOrder() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long firstPaymentId = createPayment(orderId, "19.99");

        mockMvc.perform(patch("/api/payment/" + firstPaymentId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk());

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(99);

        Long secondPaymentId = insertPayment(orderId, "19.99", PaymentStatus.failed);

        mockMvc.perform(patch("/api/payment/" + secondPaymentId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Payment can only be marked paid while the order is pending"));

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(99);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.paid);
        assertThat(paymentRepository.findById(secondPaymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.failed);
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void cancelledOrderCannotCreateOrMarkPaymentPaid() throws Exception {
        ProductVariant variant = createVariant(100);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Long paymentId = insertPendingPayment(orderId, "19.99");

        setOrderStatus(orderId, OrderStatus.cancelled);

        mockMvc.perform(post("/api/payment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId, "19.99")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Payments can only be created for pending orders"));

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Payment can only be marked paid while the order is pending"));

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(100);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.cancelled);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.pending);
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void pendingOrderCanBePaidAndStockAppliedOnce() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 2);
        Long paymentId = createPayment(orderId, "39.98");

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("paid"));

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.paid);
        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);

        mockMvc.perform(patch("/api/payment/" + paymentId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"paid\"}"))
            .andExpect(status().isOk());

        assertThat(productVariantRepository.findById(variant.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);
        assertThat(inventoryTransactionRepository.findByOrderIdOrderByCreatedAtDesc(orderId)).hasSize(1);
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCannotUpdateOrDeleteProductVariant() throws Exception {
        ProductVariant variant = createVariant(10);

        mockMvc.perform(put("/api/product-variants/" + variant.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(productVariantJson(variant.getProductId(), "HACK-SKU", "Hacked", "0.01", "0.01", 0, false)))
            .andExpect(status().isForbidden());

        ProductVariant afterUpdate = productVariantRepository.findById(variant.getId()).orElseThrow();
        assertThat(afterUpdate.getSku()).isEqualTo(variant.getSku());
        assertThat(afterUpdate.getVariantName()).isEqualTo("Black / Medium");
        assertThat(afterUpdate.getPrice()).isEqualByComparingTo("19.99");
        assertThat(afterUpdate.getCost()).isEqualByComparingTo("9.50");
        assertThat(afterUpdate.getStockQuantity()).isEqualTo(10);

        mockMvc.perform(delete("/api/product-variants/" + variant.getId()))
            .andExpect(status().isForbidden());

        assertThat(productVariantRepository.findById(variant.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminCanUpdateAndDeleteProductVariant() throws Exception {
        ProductVariant variant = createVariant(10);

        mockMvc.perform(put("/api/product-variants/" + variant.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(productVariantJson(variant.getProductId(), "UPDATED-SKU", "Large / White", "24.99", "11.00", 4, true)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(variant.getId()))
            .andExpect(jsonPath("$.sku").value("UPDATED-SKU"))
            .andExpect(jsonPath("$.variantName").value("Large / White"))
            .andExpect(jsonPath("$.cost").value(11.00))
            .andExpect(jsonPath("$.stockQuantity").value(4));

        ProductVariant afterUpdate = productVariantRepository.findById(variant.getId()).orElseThrow();
        assertThat(afterUpdate.getSku()).isEqualTo("UPDATED-SKU");
        assertThat(afterUpdate.getPrice()).isEqualByComparingTo("24.99");
        assertThat(afterUpdate.getCost()).isEqualByComparingTo("11.00");
        assertThat(afterUpdate.getStockQuantity()).isEqualTo(4);

        mockMvc.perform(delete("/api/product-variants/" + variant.getId()))
            .andExpect(status().isNoContent());

        assertThat(productVariantRepository.findById(variant.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminCreateVariantResponseIncludesCost() throws Exception {
        ProductVariant existing = createVariant(1);

        mockMvc.perform(post("/api/product-variants")
                .contentType(MediaType.APPLICATION_JSON)
                .content(productVariantJson(existing.getProductId(), "ADMIN-COST-" + System.nanoTime(),
                                            "Admin Cost", "24.99", "12.00", 5, true)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.cost").value(12.00));
    }

    @Test
    void anonymousCannotUpdateOrDeleteProductVariant() throws Exception {
        ProductVariant variant = createVariant(10);

        mockMvc.perform(put("/api/product-variants/" + variant.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(productVariantJson(variant.getProductId(), "ANON-SKU", "Anon", "1.00", "1.00", 1, true)))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/product-variants/" + variant.getId()))
            .andExpect(status().isUnauthorized());

        assertThat(productVariantRepository.findById(variant.getId())).isPresent();
    }

    @Test
    void anonymousCanReadProductVariants() throws Exception {
        ProductVariant variant = createVariant(10);

        mockMvc.perform(get("/api/product-variants"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").exists())
            .andExpect(jsonPath("$[0].cost").doesNotExist());

        mockMvc.perform(get("/api/product-variants/" + variant.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(variant.getId()))
            .andExpect(jsonPath("$.cost").doesNotExist());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void customerOrderResponsesDoNotExposeUnitCost() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 2);
        Long itemId = firstItemId(orderId);

        mockMvc.perform(get("/api/order/" + orderId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].unitCost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist());

        mockMvc.perform(get("/api/order-items").param("orderId", orderId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].unitCost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist());

        mockMvc.perform(get("/api/order-items/" + itemId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unitCost").doesNotExist());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void cartResponsesDoNotExposeCost() throws Exception {
        ProductVariant variant = createVariant(10);

        MvcResult cartCreated = mockMvc.perform(post("/api/cart")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":" + user.getId() + "}"))
            .andExpect(status().isCreated())
            .andReturn();
        Number cartId = JsonPath.read(cartCreated.getResponse().getContentAsString(), "$.id");

        MvcResult itemCreated = mockMvc.perform(post("/api/cart-items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"cartId\":" + cartId.longValue() + "," +
                    "\"variantId\":" + variant.getId() + "," +
                    "\"quantity\":2" +
                "}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$..cost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist())
            .andReturn();
        Number itemId = JsonPath.read(itemCreated.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/cart"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$..cost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist());

        mockMvc.perform(get("/api/cart/" + cartId.longValue()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$..cost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist());

        mockMvc.perform(get("/api/cart-items").param("cartId", cartId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$..cost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist());

        mockMvc.perform(get("/api/cart-items/" + itemId.longValue()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$..cost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist());

        mockMvc.perform(post("/api/cart/" + cartId.longValue() + "/convert")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"shippingRecipientName\":\"Recipient\"," +
                    "\"shippingPhone\":\"012345678\"," +
                    "\"shippingAddressLine\":\"Street 1\"," +
                    "\"shippingCity\":\"Phnom Penh\"," +
                    "\"shippingProvince\":\"Phnom Penh\"" +
                "}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$..cost").doesNotExist())
            .andExpect(jsonPath("$..unitCost").doesNotExist());
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCannotCreateShipmentForOwnOrder() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        long before = shipmentRepository.count();

        mockMvc.perform(post("/api/shipment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(shipmentJson(orderId, "DHL", "TRK-USER")))
            .andExpect(status().isForbidden());

        assertThat(shipmentRepository.count()).isEqualTo(before);
        assertThat(shipmentRepository.findByOrder_Id(orderId)).isEmpty();
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCannotUpdateOrDeleteOwnShipment() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);
        Shipment shipment = insertShipment(orderId, "DHL", "TRK-ORIGINAL");

        mockMvc.perform(put("/api/shipment/" + shipment.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(shipmentJson(orderId, "FedEx", "TRK-HACKED")))
            .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/shipment/" + shipment.getId()))
            .andExpect(status().isForbidden());

        Shipment unchanged = shipmentRepository.findById(shipment.getId()).orElseThrow();
        assertThat(unchanged.getCarrier()).isEqualTo("DHL");
        assertThat(unchanged.getTrackingNumber()).isEqualTo("TRK-ORIGINAL");
    }

    @Test
    @WithMockUser(username = "admin@test.local", roles = "ADMIN")
    void adminCanCreateUpdateAndDeleteShipment() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderWithItem(variant.getId(), 1);

        MvcResult created = mockMvc.perform(post("/api/shipment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(shipmentJson(orderId, "DHL", "TRK-CREATED")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.carrier").value("DHL"))
            .andReturn();
        Number shipmentId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mockMvc.perform(put("/api/shipment/" + shipmentId.longValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content(shipmentJson(orderId, "FedEx", "TRK-UPDATED")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.carrier").value("FedEx"))
            .andExpect(jsonPath("$.trackingNumber").value("TRK-UPDATED"));

        mockMvc.perform(delete("/api/shipment/" + shipmentId.longValue()))
            .andExpect(status().isOk());

        assertThat(shipmentRepository.findById(shipmentId.longValue())).isEmpty();
    }

    @Test
    void anonymousCannotWriteShipments() throws Exception {
        ProductVariant variant = createVariant(10);
        Long orderId = createOrderFor(user, variant.getId(), 1);
        Shipment shipment = insertShipment(orderId, "DHL", "TRK-ORIGINAL");
        long before = shipmentRepository.count();

        mockMvc.perform(post("/api/shipment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(shipmentJson(orderId, "DHL", "TRK-ANON")))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(put("/api/shipment/" + shipment.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(shipmentJson(orderId, "FedEx", "TRK-HACKED")))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/shipment/" + shipment.getId()))
            .andExpect(status().isUnauthorized());

        assertThat(shipmentRepository.count()).isEqualTo(before);
        Shipment unchanged = shipmentRepository.findById(shipment.getId()).orElseThrow();
        assertThat(unchanged.getCarrier()).isEqualTo("DHL");
        assertThat(unchanged.getTrackingNumber()).isEqualTo("TRK-ORIGINAL");
    }

    @Test
    @WithMockUser(username = "user@test.local", roles = "USER")
    void userCanReadOwnShipmentsButNotAnotherCustomers() throws Exception {
        ProductVariant variant = createVariant(10);
        Long ownOrderId = createOrderFor(user, variant.getId(), 1);
        Long otherOrderId = createOrderFor(other, variant.getId(), 1);
        Shipment own = insertShipment(ownOrderId, "DHL", "TRK-OWN");
        Shipment another = insertShipment(otherOrderId, "FedEx", "TRK-OTHER");

        mockMvc.perform(get("/api/shipment"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(own.getId()))
            .andExpect(jsonPath("$[1]").doesNotExist());

        mockMvc.perform(get("/api/shipment/" + own.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(own.getId()))
            .andExpect(jsonPath("$.trackingNumber").value("TRK-OWN"));

        mockMvc.perform(get("/api/shipment/" + another.getId()))
            .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/shipment").param("orderId", otherOrderId.toString()))
            .andExpect(status().isNotFound());
    }

    private Long createOrderWithItem(Long variantId, int quantity) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/order")
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderWithItemsJson(user.getId(), variantId, quantity)))
            .andExpect(status().isCreated())
            .andReturn();

        Number orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        return orderId.longValue();
    }

    private Long createOrderFor(Customer owner, Long variantId, int quantity) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/order")
                .with(SecurityMockMvcRequestPostProcessors.user(owner.getEmail()).roles(owner.getRole().name()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderWithItemsJson(owner.getId(), variantId, quantity)))
            .andExpect(status().isCreated())
            .andReturn();

        Number orderId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        return orderId.longValue();
    }

    private Shipment insertShipment(Long orderId, String carrier, String trackingNumber){
        Order order = orderRepository.findById(orderId).orElseThrow();
        Shipment shipment = new Shipment();
        shipment.setOrder(order);
        shipment.setCarrier(carrier);
        shipment.setTrackingNumber(trackingNumber);
        shipment.setStatus(ShipmentStatus.pending);
        return shipmentRepository.saveAndFlush(shipment);
    }

    private String shipmentJson(Long orderId, String carrier, String trackingNumber){
        return "{" +
            "\"orderId\":" + orderId + "," +
            "\"carrier\":\"" + carrier + "\"," +
            "\"trackingNumber\":\"" + trackingNumber + "\"" +
        "}";
    }

    private Long createPayment(Long orderId, String amount) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/payment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson(orderId, amount)))
            .andExpect(status().isCreated())
            .andReturn();

        Number paymentId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        return paymentId.longValue();
    }

    private Long insertPendingPayment(Long orderId, String amount){
        return insertPayment(orderId, amount, PaymentStatus.pending);
    }

    private Long insertPayment(Long orderId, String amount, PaymentStatus status){
        paymentRepository.flush();
        var order = orderRepository.findById(orderId).orElseThrow();
        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setMethod(PaymentMethod.card);
        payment.setAmount(new BigDecimal(amount));
        payment.setStatus(status);
        return paymentRepository.saveAndFlush(payment).getId();
    }

    private String orderItemJson(Long orderId, Long variantId, int quantity){
        return "{" +
            "\"orderId\":" + orderId + "," +
            "\"variantId\":" + variantId + "," +
            "\"quantity\":" + quantity +
        "}";
    }

    private void setOrderStatus(Long orderId, OrderStatus status){
        var order = orderRepository.findById(orderId).orElseThrow();
        order.setStatus(status);
        order.setStockApplied(status == OrderStatus.paid || status == OrderStatus.shipped || status == OrderStatus.delivered);
        orderRepository.saveAndFlush(order);
    }

    private Long firstItemId(Long orderId){
        return orderItemRepository.findByOrderId(orderId).get(0).getId();
    }

    private BigDecimal orderTotal(Long orderId){
        return orderRepository.findById(orderId).orElseThrow().getTotal();
    }

    private Customer createCustomer(String email, Role role){
        Customer customer = new Customer();
        customer.setUserName("Test " + role);
        customer.setEmail(email);
        customer.setPhone("012345678");
        customer.setPasswordHash(passwordEncoder.encode("password123"));
        customer.setCreatedAt(LocalDateTime.now());
        customer.setRole(role);
        return customerReposity.save(customer);
    }

    private String addressJson(Long customerId){
        return "{" +
            "\"customerId\":" + customerId + "," +
            "\"recipientName\":\"Recipient\"," +
            "\"phone\":\"012345678\"," +
            "\"addressLine\":\"Street 1\"," +
            "\"city\":\"Phnom Penh\"," +
            "\"province\":\"Phnom Penh\"," +
            "\"isDefault\":false" +
        "}";
    }

    private String orderJson(Long customerId){
        ProductVariant variant = createVariant(10);
        return orderWithItemsJson(customerId, variant.getId(), 1);
    }

    private String orderUpdateJson(Long customerId, String recipient, String phone, String addressLine,
                                   String city, String province){
        return "{" +
            "\"customerId\":" + customerId + "," +
            "\"shippingRecipientName\":\"" + recipient + "\"," +
            "\"shippingPhone\":\"" + phone + "\"," +
            "\"shippingAddressLine\":\"" + addressLine + "\"," +
            "\"shippingCity\":\"" + city + "\"," +
            "\"shippingProvince\":\"" + province + "\"" +
        "}";
    }

    private String orderWithItemsJson(Long customerId, Long variantId, int quantity){
        return "{" +
            "\"customerId\":" + customerId + "," +
            "\"shippingRecipientName\":\"Recipient\"," +
            "\"shippingPhone\":\"012345678\"," +
            "\"shippingAddressLine\":\"Street 1\"," +
            "\"shippingCity\":\"Phnom Penh\"," +
            "\"shippingProvince\":\"Phnom Penh\"," +
            "\"items\":[{\"variantId\":" + variantId + ",\"quantity\":" + quantity + "}]" +
        "}";
    }

    private String paymentJson(Long orderId, String amount){
        return "{" +
            "\"orderId\":" + orderId + "," +
            "\"method\":\"card\"," +
            "\"amount\":" + amount +
        "}";
    }

    private String paymentUpdateJson(Long orderId, String method, String amount, String transectionRef){
        return "{" +
            "\"orderId\":" + orderId + "," +
            "\"method\":\"" + method + "\"," +
            "\"amount\":" + amount + "," +
            "\"transectionRef\":\"" + transectionRef + "\"" +
        "}";
    }

    private String productVariantJson(Long productId, String sku, String variantName, String price, String cost, int stock, boolean active){
        return "{" +
            "\"productId\":" + productId + "," +
            "\"sku\":\"" + sku + "\"," +
            "\"variantName\":\"" + variantName + "\"," +
            "\"price\":" + price + "," +
            "\"cost\":" + cost + "," +
            "\"stockQuantity\":" + stock + "," +
            "\"isActive\":" + active +
        "}";
    }

    private ProductVariant createVariant(int stock){
        Category category = new Category();
        category.setName("Clothing");
        category.setSlug("clothing-" + System.nanoTime());
        category = categoryRepository.save(category);

        Product product = new Product();
        product.setCategoryId(category.getId());
        product.setName("Cotton T-Shirt");
        product.setDescription("Test product");
        product.setIsActive(true);
        product.setCreatedAt(LocalDateTime.now());
        product = productRepository.save(product);

        ProductVariant variant = new ProductVariant();
        variant.setProductId(product.getId());
        variant.setSku("SKU-" + System.nanoTime());
        variant.setVariantName("Black / Medium");
        variant.setPrice(new BigDecimal("19.99"));
        variant.setCost(new BigDecimal("9.50"));
        variant.setStockQuantity(stock);
        variant.setIsActive(true);
        variant.setCreatedAt(LocalDateTime.now());
        return productVariantRepository.save(variant);
    }
}
