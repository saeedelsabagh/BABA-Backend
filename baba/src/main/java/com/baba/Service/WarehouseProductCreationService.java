package com.baba.Service;

import com.baba.dto.ProductDTO;
import com.baba.dto.ProductPriceDTO;
import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.WarehouseStock;
import com.baba.enums.PriceCategory;
import com.baba.exception.ResourceNotFoundException;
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
    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository stockRepository;

    public WarehouseProductCreationService(ProductService products, ProductPriceService prices,
            WarehouseStockService stocks, WarehouseRepository warehouseRepository,
            WarehouseStockRepository stockRepository) {
        this.products = products;
        this.prices = prices;
        this.stocks = stocks;
        this.warehouseRepository = warehouseRepository;
        this.stockRepository = stockRepository;
    }

    public record CreateRequest(String name, String unit, String code, String description,
            BigDecimal purchasePrice, BigDecimal wholesalePrice, BigDecimal retailPrice, BigDecimal quantity,
            BigDecimal lowStockThreshold) {}

    public record UpdateRequest(String name, String unit, String code, String description,
            BigDecimal purchasePrice, BigDecimal wholesalePrice, BigDecimal retailPrice,
            BigDecimal quantity, BigDecimal lowStockThreshold, Long version) {}

    @Transactional
    public WarehouseStockDTO create(Long warehouseId, CreateRequest request) {
        CreateRequest values = request == null
                ? new CreateRequest(null, null, null, null, null, null, null, null, null)
                : request;
        if (warehouseId == null || !warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException("Warehouse not found: " + warehouseId);
        }
        products.rejectDuplicateNameInWarehouse(values.name(), warehouseId, null);
        request = values;
        ProductDTO product = new ProductDTO();
        product.setName(request.name());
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
        stock.setQuantity(request.quantity() == null ? BigDecimal.ZERO : request.quantity());
        stock.setLowStockThreshold(request.lowStockThreshold() == null ? BigDecimal.ZERO : request.lowStockThreshold());
        return stocks.addProductToWarehouse(stock);
    }

    @Transactional
    public WarehouseStockDTO update(Long stockId, UpdateRequest request) {
        WarehouseStock current = stockRepository.findById(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        UpdateRequest values = request == null
                ? new UpdateRequest(current.getProduct().getName(), current.getProduct().getUnit(),
                        current.getProduct().getCode(), current.getProduct().getDescription(),
                        current.getProduct().getPurchasePrice(), current.getProduct().getWholesalePrice(),
                        null, current.getQuantity(), current.getLowStockThreshold(), current.getVersion())
                : request;
        request = values;
        Long productId = current.getProduct().getId();
        ProductDTO product = new ProductDTO();
        product.setName(request.name());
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
        stock.setQuantity(request.quantity() == null ? current.getQuantity() : request.quantity());
        stock.setLowStockThreshold(request.lowStockThreshold() == null ? current.getLowStockThreshold() : request.lowStockThreshold());
        stock.setVersion(request.version());
        return stocks.updateWarehouseStock(stockId, stock);
    }

    private void updatePrice(Long productId, PriceCategory category, BigDecimal amount) {
        ProductPriceDTO existing = prices.getProductPrices(productId).stream()
                .filter(item -> item.getCategory() == category).findFirst().orElse(null);
        if (amount == null) {
            return;
        }
        ProductPriceDTO price = new ProductPriceDTO();
        price.setProductId(productId);
        price.setCategory(category);
        price.setPrice(amount);
        if (existing == null) prices.create(price);
        else prices.update(existing.getId(), price);
    }

    private void createPrice(Long productId, PriceCategory category, BigDecimal amount) {
        if (amount == null) return;
        ProductPriceDTO price = new ProductPriceDTO();
        price.setProductId(productId);
        price.setCategory(category);
        price.setPrice(amount);
        prices.create(price);
    }
}
