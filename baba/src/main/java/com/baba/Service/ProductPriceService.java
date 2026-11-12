package com.baba.Service;

import com.baba.dto.ProductPriceDTO;
import com.baba.entity.Product;
import com.baba.entity.ProductPrice;
import com.baba.enums.PriceCategory;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.ProductPriceRepository;
import com.baba.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import java.util.List;

@Service
@Transactional
public class ProductPriceService {

    private final ProductPriceRepository priceRepository;
    private final ProductRepository productRepository;

    public ProductPriceService(
            ProductPriceRepository priceRepository,
            ProductRepository productRepository
    ) {
        this.priceRepository = priceRepository;
        this.productRepository = productRepository;
    }

    public ProductPriceDTO create(ProductPriceDTO dto) {
        ProductPrice price = convertToEntity(dto);
        ensureUnique(price.getProduct().getId(), price.getCategory(), null);
        return convertToDTO(priceRepository.save(price));
    }

    @Transactional(readOnly = true)
    public List<ProductPriceDTO> getAllProductPrices() {
        return priceRepository.findAll().stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ProductPriceDTO> getProductPrices(Long productId) {
        if (productId == null) {
            throw new BusinessRuleException("Product ID is required");
        }
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product not found: " + productId);
        }
        return priceRepository.findByProductId(productId).stream()
                .map(this::convertToDTO)
                .toList();
    }

    public ProductPriceDTO update(Long priceId, ProductPriceDTO dto) {
        ProductPrice existing = findPrice(priceId);
        ProductPrice updatedValues = convertToEntity(dto);
        ensureUnique(
                updatedValues.getProduct().getId(),
                updatedValues.getCategory(),
                priceId
        );

        existing.setProduct(updatedValues.getProduct());
        existing.setCategory(updatedValues.getCategory());
        existing.setPrice(updatedValues.getPrice());
        return convertToDTO(priceRepository.save(existing));
    }

    public void delete(Long priceId) {
        priceRepository.delete(findPrice(priceId));
    }

    public ProductPrice convertToEntity(ProductPriceDTO dto) {
        if (dto == null || dto.getProductId() == null || dto.getCategory() == null
                || dto.getPrice() == null || dto.getPrice().signum() < 0) {
            throw new BusinessRuleException(
                    "Product, price category, and a non-negative price are required"
            );
        }

        Product product = productRepository.findById(dto.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found: " + dto.getProductId()
                ));

        ProductPrice price = new ProductPrice();
        price.setProduct(product);
        price.setCategory(dto.getCategory());
        price.setPrice(dto.getPrice());
        return price;
    }

    public ProductPriceDTO convertToDTO(ProductPrice price) {
        if (price == null) return null;

        ProductPriceDTO dto = new ProductPriceDTO();
        dto.setId(price.getId());
        dto.setProductId(price.getProduct().getId());
        dto.setProductName(price.getProduct().getName());
        dto.setCategory(price.getCategory());
        dto.setPrice(price.getPrice());
        return dto;
    }

    private ProductPrice findPrice(Long priceId) {
        if (priceId == null) {
            throw new BusinessRuleException("Product price ID is required");
        }
        return priceRepository.findById(priceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product price not found: " + priceId
                ));
    }

    private void ensureUnique(Long productId, PriceCategory category, Long currentId) {
        priceRepository.findByProductIdAndCategory(productId, category)
                .filter(existing -> !existing.getId().equals(currentId))
                .ifPresent(existing -> {
                    throw new DuplicateResourceException(
                            "A price already exists for this product and category"
                    );
                });
    }
}
