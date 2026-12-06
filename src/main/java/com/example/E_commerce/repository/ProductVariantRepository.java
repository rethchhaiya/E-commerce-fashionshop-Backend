package com.example.E_commerce.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.E_commerce.models.ProductVariant;

import jakarta.persistence.LockModeType;

/**
 * ProductVariantRepository
 */
public interface ProductVariantRepository extends JpaRepository<ProductVariant, Long>{
    boolean existsBySku(String sku);

    boolean existsBySkuAndIdNot(String sku, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select variant from ProductVariant variant where variant.id = :id")
    Optional<ProductVariant> findByIdForUpdate(@Param("id") Long id);
}
