package com.example.E_commerce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.E_commerce.models.Category;
import com.example.E_commerce.models.Customer;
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
import com.example.E_commerce.repository.ShipmentRepository;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
class GlobalExceptionHandlerIntegrationTest {

    private static final String UNAUTHORIZED_BODY =
        "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Authentication required\"}";
    private static final String FORBIDDEN_BODY =
        "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"Access denied\"}";
    private static final String CONFLICT_MESSAGE = "The request conflicts with existing data";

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
    private InventoryTransactionRepository inventoryTransactionRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private ShipmentRepository shipmentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Customer user;
    private Customer admin;
    private Category category;
    private Product product;
    private ProductVariant variantA;
    private ProductVariant variantB;
    private final List<Long> orderIds = new ArrayList<>();

    @BeforeEach
    void setUp(){
        String suffix = Long.toString(System.nanoTime());
        user = createCustomer("handler-user-" + suffix + "@test.local", Role.USER);
        admin = createCustomer("handler-admin-" + suffix + "@test.local", Role.ADMIN);

        category = new Category();
        category.setName("Handler Test " + suffix);
        category.setSlug("handler-test-" + suffix);
        category = categoryRepository.save(category);

        product = new Product();
        product.setCategoryId(category.getId());
        product.setName("Handler Test Product");
        product.setDescription("exception handler test");
        product.setIsActive(true);
        product.setCreatedAt(LocalDateTime.now());
        product = productRepository.save(product);

        variantA = createVariant("HANDLER-A-" + suffix);
        variantB = createVariant("HANDLER-B-" + suffix);
    }

    @AfterEach
    void cleanUp(){
        for(Long orderId : orderIds){
            inventoryTransactionRepository.deleteAll(
                inventoryTransactionRepository.findByOrderIdOrderByCreatedAtDesc(orderId));
            shipmentRepository.deleteAll(shipmentRepository.findByOrder_Id(orderId));
            paymentRepository.deleteAll(paymentRepository.findByOrder_Id(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        orderIds.clear();

        productVariantRepository.deleteById(variantA.getId());
        productVariantRepository.deleteById(variantB.getId());
        productRepository.deleteById(product.getId());
        categoryRepository.deleteById(category.getId());
        customerRepository.deleteById(user.getId());
        customerRepository.deleteById(admin.getId());
    }

    @Test
    void invalidBodyReturns400WithFieldNamesInProjectShape() throws Exception {
        mockMvc.perform(post("/api/product-variants")
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{" +
                    "\"productId\":" + product.getId() + "," +
                    "\"sku\":\"   \"," +
                    "\"variantName\":\"Invalid\"," +
                    "\"price\":-1," +
                    "\"cost\":0," +
                    "\"stockQuantity\":1," +
                    "\"isActive\":true" +
                "}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.error").value("Bad request"))
            .andExpect(jsonPath("$.message").value(containsString("sku")))
            .andExpect(jsonPath("$.message").value(containsString("price")));
    }

    @Test
    void malformedJsonReturns400InProjectShape() throws Exception {
        mockMvc.perform(post("/api/product-variants")
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.error").value("Bad request"))
            .andExpect(jsonPath("$.message").value("Malformed or unreadable request body"));
    }

    @Test
    void foreignKeyConstraintViolationReturns409WithoutLeakingDetails() throws Exception {
        Long orderId = createOrderWithVariant(variantA);

        MvcResult result = mockMvc.perform(delete("/api/product-variants/" + variantA.getId())
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.error").value("Conflict"))
            .andExpect(jsonPath("$.message").value(CONFLICT_MESSAGE))
            .andReturn();

        String body = result.getResponse().getContentAsString().toLowerCase();
        assertThat(body)
            .doesNotContain("constraint")
            .doesNotContain("violates")
            .doesNotContain("sql")
            .doesNotContain("product_variants")
            .doesNotContain("order_items")
            .doesNotContain("uq_");

        assertThat(orderRepository.findById(orderId)).isPresent();
        assertThat(productVariantRepository.findById(variantA.getId())).isPresent();
    }

    @Test
    void anonymousProtectedEndpointStillReturnsExact401Body() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/customer"))
            .andExpect(status().isUnauthorized())
            .andReturn();

        assertThat(result.getResponse().getContentAsString()).isEqualTo(UNAUTHORIZED_BODY);
    }

    @Test
    void userOnMethodSecuredEndpointStillReturnsExact403Body() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/customer")
                .with(SecurityMockMvcRequestPostProcessors.user(user.getEmail()).roles("USER")))
            .andExpect(status().isForbidden())
            .andReturn();

        assertThat(result.getResponse().getContentAsString()).isEqualTo(FORBIDDEN_BODY);
    }

    @Test
    void userHittingServiceLevelRequireAdminStillReturnsExact403Body() throws Exception {
        // Token/mock authority says ADMIN so @PreAuthorize passes, but the database role is USER,
        // so ProductVariantService.requireAdmin() throws the service-level AccessDeniedException.
        MvcResult result = mockMvc.perform(delete("/api/product-variants/" + variantA.getId())
                .with(SecurityMockMvcRequestPostProcessors.user(user.getEmail()).roles("ADMIN")))
            .andExpect(status().isForbidden())
            .andReturn();

        assertThat(result.getResponse().getContentAsString()).isEqualTo(FORBIDDEN_BODY);
        assertThat(productVariantRepository.findById(variantA.getId())).isPresent();
    }

    @Test
    void unknownIdStillReturns404() throws Exception {
        mockMvc.perform(get("/api/product/999999999"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.error").value("Not found"));
    }

    @Test
    void wrongHttpMethodReturns405AndKeepsAllowHeader() throws Exception {
        mockMvc.perform(delete("/api/product")
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN")))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(header().string("Allow", containsString("GET")))
            .andExpect(jsonPath("$.status").value(405))
            .andExpect(jsonPath("$.error").value("Method not allowed"));
    }

    private Long createOrderWithVariant(ProductVariant variant) throws Exception {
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

    private Customer createCustomer(String email, Role role){
        Customer customer = new Customer();
        customer.setUserName("Handler Test " + role);
        customer.setEmail(email);
        customer.setPhone("012345678");
        customer.setPasswordHash(passwordEncoder.encode("password123"));
        customer.setCreatedAt(LocalDateTime.now());
        customer.setRole(role);
        return customerRepository.save(customer);
    }

    private ProductVariant createVariant(String sku){
        ProductVariant variant = new ProductVariant();
        variant.setProductId(product.getId());
        variant.setSku(sku);
        variant.setVariantName("Handler Test Variant");
        variant.setPrice(new BigDecimal("19.99"));
        variant.setCost(new BigDecimal("9.50"));
        variant.setStockQuantity(10);
        variant.setIsActive(true);
        variant.setCreatedAt(LocalDateTime.now());
        return productVariantRepository.save(variant);
    }
}
