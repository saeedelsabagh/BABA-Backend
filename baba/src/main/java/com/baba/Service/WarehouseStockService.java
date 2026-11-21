package com.baba.Service;

import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.InventoryMovement;
import com.baba.entity.CustomerPrice;
import com.baba.security.CustomerPrivacyAccess;
import com.baba.entity.Product;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.MovementType;
import com.baba.enums.CustomerCategory;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.CustomerPriceRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class WarehouseStockService {

    private final WarehouseStockRepository stockRepository;
    private final WarehouseRepository warehouseRepository;
    private final ProductRepository productRepository;
    private final InventoryMovementRepository movementRepository;
    private final CustomerPriceRepository customerPriceRepository;

    public WarehouseStockService(
            WarehouseStockRepository stockRepository,
            WarehouseRepository warehouseRepository,
            ProductRepository productRepository,
            InventoryMovementRepository movementRepository,
            CustomerPriceRepository customerPriceRepository
    ) {
        this.stockRepository = stockRepository;
        this.warehouseRepository = warehouseRepository;
        this.productRepository = productRepository;
        this.movementRepository = movementRepository;
        this.customerPriceRepository = customerPriceRepository;
    }

    @Transactional(readOnly = true)
    public List<WarehouseStockDTO> getWarehouseItems(Long warehouseId) {
        if (warehouseId == null) {
            throw new BusinessRuleException("Warehouse ID is required");
        }
        if (!warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException("Warehouse not found: " + warehouseId);
        }

        List<WarehouseStock> stocks = stockRepository.findByWarehouseIdOrderByProductNameAsc(warehouseId);
        if (!CustomerPrivacyAccess.isAdmin()) {
            return stocks.stream().map(stock -> convertToDTO(stock, null)).toList();
        }
        // Older stock rows do not have a supplier. Use the last active purchase in this warehouse.
        List<Long> missingSupplierProductIds = stocks.stream()
                .filter(stock -> stock.getValuationSupplierId() == null)
                .map(stock -> stock.getProduct().getId()).toList();
        Map<Long, Long> purchasedFrom = missingSupplierProductIds.isEmpty() ? Map.of() :
                movementRepository.findPurchaseMovementsForWarehouse(warehouseId, missingSupplierProductIds).stream()
                        .filter(m -> m.getInvoiceItem().getInvoice().getCustomer() != null)
                        .collect(Collectors.toMap(m -> m.getProduct().getId(),
                                m -> m.getInvoiceItem().getInvoice().getCustomer().getId(), (first, later) -> first));
        List<Long> productIds = stocks.stream().map(s -> s.getProduct().getId()).distinct().toList();
        List<Long> supplierIds = stocks.stream().map(s -> s.getValuationSupplierId() == null
                        ? purchasedFrom.get(s.getProduct().getId()) : s.getValuationSupplierId())
                .filter(id -> id != null).distinct().toList();
        Map<PriceKey, CustomerPrice> prices = supplierIds.isEmpty() ? Map.of() :
                customerPriceRepository.findByProductIdInAndCustomerIdIn(productIds, supplierIds).stream()
                        .filter(this::eligibleSupplierPrice)
                        .collect(Collectors.toMap(p -> new PriceKey(p.getProduct().getId(), p.getCustomer().getId()), Function.identity()));
        return stocks.stream().map(stock -> convertToDTO(stock,
                prices.get(new PriceKey(stock.getProduct().getId(), stock.getValuationSupplierId() == null
                        ? purchasedFrom.get(stock.getProduct().getId()) : stock.getValuationSupplierId())))).toList();
    }

    public WarehouseStockDTO addProductToWarehouse(WarehouseStockDTO dto) {
        if (dto == null || dto.getWarehouseId() == null
                || dto.getProductId() == null || dto.getQuantity() == null) {
            throw new BusinessRuleException(
                    "Warehouse, product, and quantity are required"
            );
        }

        if (dto.getQuantity() < 0) {
            throw new BusinessRuleException(
                    "Initial stock quantity cannot be negative"
            );
        }

        if (stockRepository.findByWarehouseIdAndProductId(
                dto.getWarehouseId(), dto.getProductId()).isPresent()) {
            throw new DuplicateResourceException(
                    "This product already has a stock record in this warehouse"
            );
        }

        WarehouseStock stock = convertToEntity(dto);
        WarehouseStock savedStock = stockRepository.save(stock);

        if (savedStock.getQuantity() > 0) {
            InventoryMovement movement = new InventoryMovement();
            movement.setProduct(savedStock.getProduct());
            movement.setWarehouse(savedStock.getWarehouse());
            movement.setType(MovementType.IN);
            movement.setQuantity(savedStock.getQuantity());
            movement.setCreatedAt(LocalDateTime.now());
            movement.setNotes("Initial stock added to warehouse");
            movementRepository.save(movement);
        }

        return convertToDTO(savedStock);
    }

    public WarehouseStockDTO updateWarehouseStock(Long stockId, WarehouseStockDTO dto) {
        if (stockId == null || dto == null || dto.getQuantity() == null) {
            throw new BusinessRuleException("Stock ID and quantity are required");
        }
        if (dto.getQuantity() < 0) {
            throw new BusinessRuleException("Stock quantity cannot be negative");
        }

        WarehouseStock stock = stockRepository.findByIdForUpdate(stockId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse stock not found: " + stockId
                ));

        if (dto.getVersion() == null || !dto.getVersion().equals(stock.getVersion())) {
            throw new BusinessRuleException(
                    "Stock changed after it was loaded; refresh it before editing"
            );
        }
        if ((dto.getWarehouseId() != null
                && !dto.getWarehouseId().equals(stock.getWarehouse().getId()))
                || (dto.getProductId() != null
                && !dto.getProductId().equals(stock.getProduct().getId()))) {
            throw new BusinessRuleException(
                    "A stock record cannot be moved to a different warehouse or product"
            );
        }

        int difference = dto.getQuantity() - stock.getQuantity();
        if (difference != 0) {
            InventoryMovement adjustment = new InventoryMovement();
            adjustment.setProduct(stock.getProduct());
            adjustment.setWarehouse(stock.getWarehouse());
            adjustment.setType(difference > 0 ? MovementType.IN : MovementType.OUT);
            adjustment.setQuantity(Math.abs(difference));
            adjustment.setCreatedAt(LocalDateTime.now());
            adjustment.setNotes("Manual warehouse stock adjustment");
            movementRepository.save(adjustment);
            stock.setQuantity(dto.getQuantity());
        }

        return convertToDTO(stock);
    }

    public void deleteWarehouseStock(Long stockId) {
        if (stockId == null) {
            throw new BusinessRuleException("Stock ID is required");
        }
        WarehouseStock stock = stockRepository.findByIdForUpdate(stockId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse stock not found: " + stockId
                ));

        if (stock.getQuantity() != 0) {
            throw new BusinessRuleException(
                    "Set the stock quantity to zero before deleting this stock record"
            );
        }
        if (movementRepository.existsByWarehouseIdAndProductId(
                stock.getWarehouse().getId(), stock.getProduct().getId())) {
            throw new BusinessRuleException(
                    "Stock record cannot be deleted because inventory history refers to it"
            );
        }
        stockRepository.delete(stock);
    }

    public WarehouseStock convertToEntity(WarehouseStockDTO dto) {
        if (dto == null || dto.getWarehouseId() == null
                || dto.getProductId() == null || dto.getQuantity() == null) {
            throw new BusinessRuleException(
                    "Warehouse, product, and quantity are required"
            );
        }

        Warehouse warehouse = warehouseRepository.findById(dto.getWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse not found: " + dto.getWarehouseId()
                ));

        Product product = productRepository.findById(dto.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found: " + dto.getProductId()
                ));

        WarehouseStock stock = new WarehouseStock();
        stock.setWarehouse(warehouse);
        stock.setProduct(product);
        stock.setQuantity(dto.getQuantity());
        return stock;
    }

    @Transactional(readOnly = true)
    public List<StockSupplierOption> getValuationSuppliers(Long stockId) {
        WarehouseStock stock = stockRepository.findById(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        return customerPriceRepository.findByProductId(stock.getProduct().getId()).stream()
                .filter(this::eligibleSupplierPrice)
                .map(price -> new StockSupplierOption(price.getCustomer().getId(),
                        price.getCustomer().getName(), price.getPrice()))
                .toList();
    }

    public WarehouseStockDTO setValuationSupplier(Long stockId, Long supplierId, Long version) {
        WarehouseStock stock = stockRepository.findByIdForUpdate(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        if (version == null || !version.equals(stock.getVersion())) {
            throw new BusinessRuleException("Stock changed after it was loaded; refresh it before editing");
        }
        if (supplierId == null) {
            stock.setValuationSupplierId(null);
        } else {
            CustomerPrice price = customerPriceRepository.findByCustomerIdAndProductId(supplierId, stock.getProduct().getId())
                    .filter(this::eligibleSupplierPrice)
                    .orElseThrow(() -> new BusinessRuleException("Supplier has no fixed price for this product"));
            stock.setValuationSupplierId(price.getCustomer().getId());
        }
        stockRepository.flush();
        return convertToDTO(stock);
    }

    private boolean eligibleSupplierPrice(CustomerPrice price) {
        return price.getCustomer().getCategory() == CustomerCategory.BIG_WHOLESALE
                && price.getCustomer().isVisible() && price.getCustomer().hasFixedPrices();
    }

    private record PriceKey(Long productId, Long supplierId) {}

    public record StockSupplierOption(Long supplierId, String supplierName, BigDecimal price) {}

    public WarehouseStockDTO convertToDTO(WarehouseStock stock) {
        if (stock == null) return null;
        if (!CustomerPrivacyAccess.isAdmin()) return convertToDTO(stock, null);
        CustomerPrice price = stock.getValuationSupplierId() == null ? null :
                customerPriceRepository.findByCustomerIdAndProductId(
                        stock.getValuationSupplierId(), stock.getProduct().getId())
                        .filter(this::eligibleSupplierPrice).orElse(null);
        return convertToDTO(stock, price);
    }

    private WarehouseStockDTO convertToDTO(WarehouseStock stock, CustomerPrice price) {
        WarehouseStockDTO dto = new WarehouseStockDTO();
        dto.setId(stock.getId());
        dto.setWarehouseId(stock.getWarehouse().getId());
        dto.setWarehouseName(stock.getWarehouse().getName());
        dto.setProductId(stock.getProduct().getId());
        dto.setProductName(stock.getProduct().getName());
        dto.setProductCode(stock.getProduct().getCode());
        dto.setQuantity(stock.getQuantity());
        dto.setVersion(stock.getVersion());
        if (!CustomerPrivacyAccess.isAdmin()) return dto;
        if (price != null) {
            dto.setValuationSupplierId(price.getCustomer().getId());
            dto.setValuationSupplierName(price.getCustomer().getName());
            dto.setPurchaseUnitCost(price.getPrice());
            dto.setStockValue(price.getPrice().multiply(BigDecimal.valueOf(stock.getQuantity())));
            dto.setValuationStatus("VALUED");
        } else if (stock.getProduct().getPurchasePrice() != null
                && stock.getProduct().getPurchasePrice().signum() > 0) {
            BigDecimal manualPrice = stock.getProduct().getPurchasePrice();
            dto.setPurchaseUnitCost(manualPrice);
            dto.setStockValue(manualPrice.multiply(BigDecimal.valueOf(stock.getQuantity())));
            dto.setValuationStatus("MANUAL_PRICE");
        } else {
            dto.setValuationStatus(stock.getValuationSupplierId() == null ? "SUPPLIER_REQUIRED" : "PRICE_UNAVAILABLE");
        }
        return dto;
    }
}
