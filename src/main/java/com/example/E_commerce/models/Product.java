package com.example.E_commerce.models;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Setter 
@Getter 
@Entity
@NoArgsConstructor
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, name = "category_id")
    private Long categoryId;

    @Column(nullable = false, name = "name")
    private String name;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "image_url", length = 2048)
    private String imageUrl;

    @Column(name = "image_public_id")
    private String imagePublicId;

    @Column(nullable = false, name = "is_active")
    private Boolean isActive;

    @Column(nullable = false, precision = 5, scale = 2, name = "discount_percentage")
    private BigDecimal discountPercentage = BigDecimal.ZERO;

    @Column(nullable = false, name = "created_at")
    private LocalDateTime createdAt;
}
