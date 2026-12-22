package com.example.E_commerce.controllers;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.E_commerce.dto.requests.ProductVariantRequest;
import com.example.E_commerce.dto.responses.AdminProductVariantResponse;
import com.example.E_commerce.dto.responses.ProductVariantResponse;
import com.example.E_commerce.services.ProductVariantService;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController 
@RequestMapping("/api/product-variants")
@Tag(name = "Product-Variants")
public class ProductVariantController {
    private final ProductVariantService productVariantService;

    public ProductVariantController(ProductVariantService productVariantService){
        this.productVariantService = productVariantService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AdminProductVariantResponse> create(@Valid @RequestBody ProductVariantRequest request){
        return ResponseEntity.status(HttpStatus.CREATED).body(productVariantService.create(request));
    }

    @GetMapping 
    public List<ProductVariantResponse> getAll(){
        return productVariantService.getAll();
    }

    @GetMapping("/admin")
    @PreAuthorize("hasRole('ADMIN')")
    public List<AdminProductVariantResponse> getAllForAdmin(){
        return productVariantService.getAllForAdmin();
    }

    @GetMapping("/{id}")
    public ProductVariantResponse getById(@PathVariable Long id){
        return productVariantService.getById(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminProductVariantResponse update(@PathVariable Long id, @Valid @RequestBody ProductVariantRequest request){
        return productVariantService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable Long id){
        productVariantService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
