package com.example.E_commerce.services;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.example.E_commerce.cloudinary.CloudinaryService;
import com.example.E_commerce.cloudinary.CloudinaryUploadResult;
import com.example.E_commerce.dto.requests.ProductRequest;
import com.example.E_commerce.dto.responses.ProductResponse;
import com.example.E_commerce.exception.DuplicateProductNameException;
import com.example.E_commerce.exception.InvalidSortException;
import com.example.E_commerce.exception.ResourceNotFoundException;
import com.example.E_commerce.mappers.ProductMapper;
import com.example.E_commerce.models.Product;
import com.example.E_commerce.repository.CategoryRepository;
import com.example.E_commerce.repository.ProductRepository;

@Service
public class ProductService {

    private static final Map<String, String> SORT_FIELDS = Map.of(
        "id", "id",
        "name", "name",
        "createdAt", "createdAt",
        "isActive", "isActive"
    );

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final ProductMapper productMapper;
    private final CloudinaryService cloudinaryService;

    public ProductService(ProductRepository productRepository, CategoryRepository categoryRepository,
            ProductMapper productMapper, CloudinaryService cloudinaryService){
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.productMapper = productMapper;
        this.cloudinaryService = cloudinaryService;
    }

    @Transactional 
    public ProductResponse create(ProductRequest request){
        validateCategory(request.getCategoryId());

        if(productRepository.existsByNameAndCategoryId(request.getName(), request.getCategoryId())){
            throw new DuplicateProductNameException("Product name already exists in this category: " + request.getName());
        }

        Product product = new Product();
        product.setCategoryId(request.getCategoryId());
        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setImageUrl(request.getImageUrl());
        product.setIsActive(request.getIsActive() == null ? true : request.getIsActive());
        product.setDiscountPercentage(request.getDiscountPercentage() == null ? BigDecimal.ZERO : request.getDiscountPercentage());
        product.setCreatedAt(LocalDateTime.now());

        Product saved = productRepository.save(product);

        return productMapper.toResponse(saved);
    }

    public List<ProductResponse> getAll(String sortBy, String direction, Boolean active){
        Sort sort = buildSort(sortBy, direction);

        List<Product> products;
        if(active == null){
            products = productRepository.findAll(sort);
        } else {
            products = productRepository.findByIsActive(active, sort);
        }

        return products.stream().map(productMapper::toResponse).collect(Collectors.toList());
    }

    public ProductResponse getById(Long id){
        return productMapper.toResponse(getEntity(id));
    }

    @Transactional 
    public ProductResponse update(Long id, ProductRequest request){

        Product product = getEntity(id);
        validateCategory(request.getCategoryId());

        if(productRepository.existsByNameAndCategoryIdAndIdNot(request.getName(), request.getCategoryId(), id)){
            throw new DuplicateProductNameException("Product name already exists in this category: " + request.getName());
        }

        product.setCategoryId(request.getCategoryId());
        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setImageUrl(request.getImageUrl());
        if(request.getIsActive() != null){
            product.setIsActive(request.getIsActive());
        }
        if(request.getDiscountPercentage() != null){
            product.setDiscountPercentage(request.getDiscountPercentage());
        }

        Product saved = productRepository.save(product);

        return productMapper.toResponse(saved);
    }

    @Transactional 
    public ProductResponse uploadImage(Long id, MultipartFile file){
        Product product = getEntity(id);
        CloudinaryUploadResult uploaded = cloudinaryService.upload(file);
        String oldPublicId = product.getImagePublicId();

        try {
            product.setImageUrl(uploaded.secureUrl());
            product.setImagePublicId(uploaded.publicId());
            Product saved = productRepository.save(product);

            if(oldPublicId != null && !oldPublicId.equals(uploaded.publicId())){
                runAfterCommit(() -> cloudinaryService.deleteQuietly(oldPublicId));
            }

            return productMapper.toResponse(saved);
        } catch(RuntimeException exception){
            cloudinaryService.deleteQuietly(uploaded.publicId());
            throw exception;
        }
    }

    @Transactional 
    public void delete(Long id){
        Product product = getEntity(id);
        String publicId = product.getImagePublicId();

        productRepository.delete(product);

        if(publicId != null){
            runAfterCommit(() -> cloudinaryService.deleteQuietly(publicId));
        }
    }

    private void runAfterCommit(Runnable action){
        if(TransactionSynchronizationManager.isSynchronizationActive()){
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit(){
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private Product getEntity(Long id){
        return productRepository.findById(id)
                                 .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + id));
    }

    private void validateCategory(Long categoryId){
        if(!categoryRepository.existsById(categoryId)){
            throw new ResourceNotFoundException("Category not found with id: " + categoryId);
        }
    }

    private Sort buildSort(String sortBy, String direction){
        String field = SORT_FIELDS.get(sortBy);
        if(field == null){
            throw new InvalidSortException("Invalid sort field: " + sortBy + ". Allowed values: id, name, createdAt, isActive");
        }

        Sort.Direction sortDirection;
        try {
            sortDirection = Sort.Direction.fromString(direction);
        } catch (IllegalArgumentException exception){
            throw new InvalidSortException("Invalid sort direction: " + direction + ". Allowed values: asc, desc");
        }

        return Sort.by(sortDirection, field);
    }
}
