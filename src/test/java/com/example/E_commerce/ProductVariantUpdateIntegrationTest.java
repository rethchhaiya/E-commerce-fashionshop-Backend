package com.example.E_commerce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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
import com.example.E_commerce.repository.ProductRepository;
import com.example.E_commerce.repository.ProductVariantRepository;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
class ProductVariantUpdateIntegrationTest {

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
    private PasswordEncoder passwordEncoder;

    private Customer user;
    private Customer admin;
    private Category category;
    private Product product;
    private ProductVariant variantA;
    private ProductVariant variantB;

    @BeforeEach
    void setUp(){
        String suffix = Long.toString(System.nanoTime());
        user = createCustomer("variant-user-" + suffix + "@test.local", Role.USER);
        admin = createCustomer("variant-admin-" + suffix + "@test.local", Role.ADMIN);

        category = new Category();
        category.setName("Variant Test " + suffix);
        category.setSlug("variant-test-" + suffix);
        category = categoryRepository.save(category);

        product = new Product();
        product.setCategoryId(category.getId());
        product.setName("Variant Test Product");
        product.setDescription("variant request test");
        product.setIsActive(true);
        product.setCreatedAt(LocalDateTime.now());
        product = productRepository.save(product);

        variantA = createVariant("VARIANT-A-" + suffix, 7, false);
        variantB = createVariant("VARIANT-B-" + suffix, 3, true);
    }

    @AfterEach
    void cleanUp(){
        productVariantRepository.deleteById(variantA.getId());
        productVariantRepository.deleteById(variantB.getId());
        productRepository.deleteById(product.getId());
        categoryRepository.deleteById(category.getId());
        customerRepository.deleteById(user.getId());
        customerRepository.deleteById(admin.getId());
    }

    @Test
    void createOmittingIsActiveAndStockDefaultsToActiveTrueAndZeroStock() throws Exception {
        String sku = "CREATED-DEFAULTS-" + System.nanoTime();

        MvcResult created = mockMvc.perform(post("/api/product-variants")
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(variantJson(product.getId(), sku, "Created With Defaults", "19.99", "9.50", null, null)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.isActive").value(true))
            .andExpect(jsonPath("$.stockQuantity").value(0))
            .andReturn();

        Number createdId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        ProductVariant saved = productVariantRepository.findById(createdId.longValue()).orElseThrow();

        assertThat(saved.getIsActive()).isTrue();
        assertThat(saved.getStockQuantity()).isZero();
    }

    @Test
    void updateOmittingIsActiveAndStockKeepsExistingValues() throws Exception {
        mockMvc.perform(put("/api/product-variants/" + variantA.getId())
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(variantJson(product.getId(), variantA.getSku(), "Variant A Updated", "20.00", "10.00", null, null)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stockQuantity").value(7))
            .andExpect(jsonPath("$.isActive").value(false))
            .andExpect(jsonPath("$.variantName").value("Variant A Updated"));

        ProductVariant afterUpdate = productVariantRepository.findById(variantA.getId()).orElseThrow();
        assertThat(afterUpdate.getStockQuantity()).isEqualTo(7);
        assertThat(afterUpdate.getIsActive()).isFalse();
        assertThat(afterUpdate.getVariantName()).isEqualTo("Variant A Updated");
    }

    @Test
    void negativeStockQuantityReturns400AndLeavesRowUnchanged() throws Exception {
        mockMvc.perform(put("/api/product-variants/" + variantA.getId())
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(variantJson(product.getId(), variantA.getSku(), "Variant A", "19.99", "9.50", -1, null)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.message").value(containsString("stockQuantity")));

        ProductVariant afterUpdate = productVariantRepository.findById(variantA.getId()).orElseThrow();
        assertThat(afterUpdate.getStockQuantity()).isEqualTo(7);
        assertThat(afterUpdate.getSku()).isEqualTo(variantA.getSku());
    }

    @Test
    void updateToAnotherVariantsSkuReturns409AndLeavesRowUnchanged() throws Exception {
        mockMvc.perform(put("/api/product-variants/" + variantA.getId())
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(variantJson(product.getId(), variantB.getSku(), "Variant A", "19.99", "9.50", null, null)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.error").value("Duplicate"))
            .andExpect(jsonPath("$.message").value("SKU already exists"));

        ProductVariant afterUpdate = productVariantRepository.findById(variantA.getId()).orElseThrow();
        assertThat(afterUpdate.getSku()).isEqualTo(variantA.getSku());
        assertThat(afterUpdate.getVariantName()).isEqualTo("Variant A");
        assertThat(afterUpdate.getStockQuantity()).isEqualTo(7);
    }

    @Test
    void updateKeepingOwnSkuReturns200() throws Exception {
        mockMvc.perform(put("/api/product-variants/" + variantA.getId())
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(variantJson(product.getId(), variantA.getSku(), "Variant A Renamed", "21.00", "11.00", 9, true)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.sku").value(variantA.getSku()))
            .andExpect(jsonPath("$.variantName").value("Variant A Renamed"));

        ProductVariant afterUpdate = productVariantRepository.findById(variantA.getId()).orElseThrow();
        assertThat(afterUpdate.getSku()).isEqualTo(variantA.getSku());
        assertThat(afterUpdate.getVariantName()).isEqualTo("Variant A Renamed");
        assertThat(afterUpdate.getStockQuantity()).isEqualTo(9);
        assertThat(afterUpdate.getIsActive()).isTrue();
    }

    @Test
    void updateWithNonexistentProductIdReturns404AndLeavesRowUnchanged() throws Exception {
        mockMvc.perform(put("/api/product-variants/" + variantA.getId())
                .with(SecurityMockMvcRequestPostProcessors.user(admin.getEmail()).roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(variantJson(999999999L, variantA.getSku(), "Variant A", "19.99", "9.50", null, null)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.error").value("Not found"))
            .andExpect(jsonPath("$.message").value(containsString("Product-variants not found with id")));

        ProductVariant afterUpdate = productVariantRepository.findById(variantA.getId()).orElseThrow();
        assertThat(afterUpdate.getProductId()).isEqualTo(product.getId());
        assertThat(afterUpdate.getSku()).isEqualTo(variantA.getSku());
        assertThat(afterUpdate.getVariantName()).isEqualTo("Variant A");
    }

    private String variantJson(Long productId, String sku, String name, String price, String cost, Integer stock, Boolean active){
        StringBuilder json = new StringBuilder("{");
        json.append("\"productId\":").append(productId).append(",");
        json.append("\"sku\":\"").append(sku).append("\",");
        json.append("\"variantName\":\"").append(name).append("\",");
        json.append("\"price\":").append(price).append(",");
        json.append("\"cost\":").append(cost);
        if(stock != null){
            json.append(",\"stockQuantity\":").append(stock);
        }
        if(active != null){
            json.append(",\"isActive\":").append(active);
        }
        json.append("}");
        return json.toString();
    }

    private Customer createCustomer(String email, Role role){
        Customer customer = new Customer();
        customer.setUserName("Variant Test " + role);
        customer.setEmail(email);
        customer.setPhone("012345678");
        customer.setPasswordHash(passwordEncoder.encode("password123"));
        customer.setCreatedAt(LocalDateTime.now());
        customer.setRole(role);
        return customerRepository.save(customer);
    }

    private ProductVariant createVariant(String sku, int stock, boolean active){
        ProductVariant variant = new ProductVariant();
        variant.setProductId(product.getId());
        variant.setSku(sku);
        variant.setVariantName(sku.contains("VARIANT-A") ? "Variant A" : "Variant B");
        variant.setPrice(new BigDecimal("19.99"));
        variant.setCost(new BigDecimal("9.50"));
        variant.setStockQuantity(stock);
        variant.setIsActive(active);
        variant.setCreatedAt(LocalDateTime.now());
        return productVariantRepository.save(variant);
    }
}
