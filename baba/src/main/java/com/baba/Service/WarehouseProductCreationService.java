package com.baba.Service;

import com.baba.dto.ProductDTO;
import com.baba.dto.ProductPriceDTO;
import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.WarehouseStock;
import com.baba.enums.PriceCategory;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.ProductRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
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
    private final WarehouseStockRepository stockRepository;

    public WarehouseProductCreationService(ProductService products, ProductPriceService prices,
            WarehouseStockService stocks, ProductRepository productRepository, WarehouseRepository warehouseRepository,
            WarehouseStockRepository stockRepository) {
        this.products = products;
        this.prices = prices;
        this.stocks = stocks;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockRepository = stockRepository;
    }

    public record CreateRequest(String name, String unit, String code, String description,
            BigDecimal purchasePrice, BigDecimal wholesalePrice, BigDecimal retailPrice, Integer quantity,
            Integer lowStockThreshold) {}

    public record UpdateRequest(String name, String unit, String code, String description,
            BigDecimal purchasePrice, BigDecimal wholesalePrice, BigDecimal retailPrice,
            Integer quantity, Integer lowStockThreshold, Long version) {}

    @Transactional
    public WarehouseStockDTO create(Long warehouseId, CreateRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()
                || request.name().length() > 150
                || (request.unit() != null && request.unit().length() > 80)
                || (request.code() != null && request.code().length() > 80)
                || (request.description() != null && request.description().length() > 255)
                || request.quantity() == null || request.quantity() < 0
                || (request.lowStockThreshold() != null && request.lowStockThreshold() < 0)
                || request.purchasePrice() == null || request.purchasePrice().signum() < 0
                || request.wholesalePrice() == null || request.wholesalePrice().signum() < 0
                || request.retailPrice() == null || request.retailPrice().signum() < 0) {
            throw new BusinessRuleException("Product, non-negative quantity, and non-negative prices are required");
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
        product.setCode(request.code());
        product.setDescription(request.description());
        product.setPurchasePrice(request.purchasePrice());
        product.setWholesalePrice(request.wholesalePrice());
        Long productId = products.create(product).getId();

        createPrice(productId, PriceCategory.MEDIUM_WHOLESALE, request.wholesalePrice());
        createPrice(productId, PriceCategory.SMALL_WHOLESALE, request.retailPrice());

        WarehouseStockDTO stock = new WarehouseStockDTO();
        stock.setWarehouseId(warehouseId);
        stock.setProductId(productId);
        stock.setQuantity(request.quantity());
        stock.setLowStockThreshold(request.lowStockThreshold() == null ? 0 : request.lowStockThreshold());
        return stocks.addProductToWarehouse(stock);
    }

    @Transactional
    public WarehouseStockDTO update(Long stockId, UpdateRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()
                || request.name().length() > 150
                || (request.unit() != null && request.unit().length() > 80)
                || (request.code() != null && request.code().length() > 80)
                || (request.description() != null && request.description().length() > 255)
                || request.quantity() == null || request.quantity() < 0 || request.version() == null
                || (request.lowStockThreshold() != null && request.lowStockThreshold() < 0)
                || request.purchasePrice() == null || request.purchasePrice().signum() < 0
                || request.wholesalePrice() == null || request.wholesalePrice().signum() < 0
                || request.retailPrice() == null || request.retailPrice().signum() < 0) {
            throw new BusinessRuleException("Product, non-negative quantity, and non-negative prices are required");
        }
        WarehouseStock current = stockRepository.findById(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        Long productId = current.getProduct().getId();
        String name = request.name().trim();
        if (productRepository.existsByNameIgnoreCaseAndIdNot(name, productId)) {
            throw new DuplicateResourceException("Another product already uses this name");
        }

        ProductDTO product = new ProductDTO();
        product.setName(name);
        product.setUnit(request.unit());
        product.setCode(request.code());
        product.setDescription(request.description());
        product.setPurchasePrice(request.purchasePrice());
        product.setWholesalePrice(request.wholesalePrice());
        products.update(productId, product);

        updatePrice(productId, PriceCategory.MEDIUM_WHOLESALE, request.wholesalePrice());
        updatePrice(productId, PriceCategory.SMALL_WHOLESALE, request.retailPrice());

        WarehouseStockDTO stock = new WarehouseStockDTO();
        stock.setWarehouseId(current.getWarehouse().getId());
        stock.setProductId(productId);
        stock.setQuantity(request.quantity());
        stock.setLowStockThreshold(request.lowStockThreshold() == null ? current.getLowStockThreshold() : request.lowStockThreshold());
        stock.setVersion(request.version());
        return stocks.updateWarehouseStock(stockId, stock);
    }

    private void updatePrice(Long productId, PriceCategory category, BigDecimal amount) {
        ProductPriceDTO price = new ProductPriceDTO();
        price.setProductId(productId);
        price.setCategory(category);
        price.setPrice(amount);
        ProductPriceDTO existing = prices.getProductPrices(productId).stream()
                .filter(item -> item.getCategory() == category).findFirst().orElse(null);
        if (existing == null) prices.create(price);
        else prices.update(existing.getId(), price);
    }

    private void createPrice(Long productId, PriceCategory category, BigDecimal amount) {
        ProductPriceDTO price = new ProductPriceDTO();
        price.setProductId(productId);
        price.setCategory(category);
        price.setPrice(amount);
        prices.create(price);
    }
}
