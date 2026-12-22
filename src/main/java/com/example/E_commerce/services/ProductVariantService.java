package com.example.E_commerce.services;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.E_commerce.dto.requests.ProductVariantRequest;
import com.example.E_commerce.dto.responses.AdminProductVariantResponse;
import com.example.E_commerce.dto.responses.ProductVariantResponse;
import com.example.E_commerce.exception.DuplicateSkuException;
import com.example.E_commerce.exception.ResourceNotFoundException;
import com.example.E_commerce.mappers.ProductVariantMapper;
import com.example.E_commerce.models.Customer;
import com.example.E_commerce.models.ProductVariant;
import com.example.E_commerce.repository.ProductRepository;
import com.example.E_commerce.repository.ProductVariantRepository;
import com.example.E_commerce.security.CurrentUserService;


@Service 
public class ProductVariantService {

    private final ProductVariantMapper productVariantMapper;
    private final ProductVariantRepository productVariantRepository;
    private final ProductRepository productRepository;
    private final CurrentUserService currentUserService;

    public ProductVariantService(ProductVariantMapper productVariantMapper, ProductVariantRepository productVariantRepository, ProductRepository productRepository, CurrentUserService currentUserService){
        this.productVariantMapper = productVariantMapper;
        this.productVariantRepository = productVariantRepository;
        this.productRepository = productRepository;
        this.currentUserService = currentUserService;
    }

    @Transactional 
    public AdminProductVariantResponse create(ProductVariantRequest request){

        //check if productId is exists or not
        validate(request);

        ProductVariant variant = new ProductVariant();
        variant.setProductId(request.getProductId());
        variant.setSku(request.getSku());
        variant.setVariantName(request.getVariantName());
        variant.setPrice(request.getPrice());
        variant.setCost(request.getCost());
        variant.setStockQuantity(request.getStockQuantity() == null ? 0 : request.getStockQuantity());
        variant.setIsActive(request.getIsActive() == null ? true : request.getIsActive());
        variant.setCreatedAt(LocalDateTime.now());

        ProductVariant saved = productVariantRepository.save(variant);
        return productVariantMapper.toAdminResponse(saved);
    }

    public List<ProductVariantResponse> getAll(){
        return productVariantRepository.findAll().stream()
                                       .map(productVariantMapper::toResponse).collect(Collectors.toList());
    }

    public List<AdminProductVariantResponse> getAllForAdmin(){
        return productVariantRepository.findAll().stream()
                                       .map(productVariantMapper::toAdminResponse).collect(Collectors.toList());
    }

    public ProductVariantResponse getById(Long id){
        return productVariantMapper.toResponse(getEntity(id));
    }

    @Transactional 
    public AdminProductVariantResponse update(Long id, ProductVariantRequest request){
        requireAdmin();
        ProductVariant productVariant = getEntity(id);
        validateUpdate(request, id);
        
        productVariant.setProductId(request.getProductId());
        productVariant.setSku(request.getSku());
        productVariant.setVariantName(request.getVariantName());
        productVariant.setPrice(request.getPrice());
        productVariant.setCost(request.getCost());
        if(request.getStockQuantity() != null){
            productVariant.setStockQuantity(request.getStockQuantity());
        }
        if(request.getIsActive() != null){
            productVariant.setIsActive(request.getIsActive());
        }

        ProductVariant saved = productVariantRepository.save(productVariant);
        return productVariantMapper.toAdminResponse(saved);
    }

    @Transactional 
    public void delete(Long id){
        requireAdmin();
        ProductVariant variant = getEntity(id);
        
        productVariantRepository.delete(variant);
    }

    private void requireAdmin(){
        Customer current = currentUserService.getCurrentCustomer();

        if(!currentUserService.isAdmin(current)){
            throw new AccessDeniedException("Only administrators can manage product variants");
        }
    }

    private void validate(ProductVariantRequest request){
        if(productVariantRepository.existsBySku(request.getSku())){
            throw new DuplicateSkuException("SKU already exists");
        }
        if(!productRepository.existsById(request.getProductId())){
            throw new ResourceNotFoundException("Product-variants not found with id: " + request.getProductId());
        }
    }

    private void validateUpdate(ProductVariantRequest request, Long id){
        if(productVariantRepository.existsBySkuAndIdNot(request.getSku(), id)){
            throw new DuplicateSkuException("SKU already exists");
        }
        if(!productRepository.existsById(request.getProductId())){
            throw new ResourceNotFoundException("Product-variants not found with id: " + request.getProductId());
        }
    }

    private ProductVariant getEntity(Long id){
        return productVariantRepository.findById(id)
                                       .orElseThrow(() -> new ResourceNotFoundException("Product-variants not found with id: " + id));
    }
}
