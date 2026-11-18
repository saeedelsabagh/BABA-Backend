package com.baba.Service;

import com.baba.dto.ProductDTO;
import com.baba.dto.ProductPriceDTO;
import com.baba.dto.WarehouseStockDTO;
import com.baba.enums.PriceCategory;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.ProductRepository;
import com.baba.repository.WarehouseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class WarehouseProductCreationService {
    private final ProductService products;
    private final ProductPriceService prices;
    private final WarehouseStockService stocks;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;

    public WarehouseProductCreationService(ProductService products, ProductPriceService prices,
            WarehouseStockService stocks, ProductRepository productRepository, WarehouseRepository warehouseRepository) {
        this.products = products;
        this.prices = prices;
        this.stocks = stocks;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
    }

    public record CreateRequest(String name, String unit, BigDecimal purchasePrice,
            BigDecimal wholesalePrice, BigDecimal retailPrice, Integer quantity) {}

    @Transactional
    public WarehouseStockDTO create(Long warehouseId, CreateRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()
                || request.quantity() == null || request.quantity() <= 0
                || request.purchasePrice() == null || request.purchasePrice().signum() < 0
                || request.wholesalePrice() == null || request.wholesalePrice().signum() < 0
                || request.retailPrice() == null || request.retailPrice().signum() < 0) {
            throw new BusinessRuleException("Product, positive quantity, and non-negative prices are required");
        }
        if (!warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException("Warehouse not found: " + warehouseId);
        }
        String name = request.name().trim();
        if (productRepository.existsByNameIgnoreCase(name)) {
            throw new DuplicateResourceException("Product already exists; add stock to the existing product");
        }
        ProductDTO product = new ProductDTO();
        product.setName(name);
        product.setUnit(request.unit());
        product.setPurchasePrice(request.purchasePrice());
        product.setWholesalePrice(request.wholesalePrice());
        Long productId = products.create(product).getId();

        createPrice(productId, PriceCategory.MEDIUM_WHOLESALE, request.wholesalePrice());
        createPrice(productId, PriceCategory.SMALL_WHOLESALE, request.retailPrice());

        WarehouseStockDTO stock = new WarehouseStockDTO();
        stock.setWarehouseId(warehouseId);
        stock.setProductId(productId);
        stock.setQuantity(request.quantity());
        return stocks.addProductToWarehouse(stock);
    }

    private void createPrice(Long productId, PriceCategory category, BigDecimal amount) {
        ProductPriceDTO price = new ProductPriceDTO();
        price.setProductId(productId);
        price.setCategory(category);
        price.setPrice(amount);
        prices.create(price);
    }
}
