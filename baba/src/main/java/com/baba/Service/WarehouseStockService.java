package com.baba.Service;

import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.InventoryMovement;
import com.baba.entity.CustomerPrice;
import com.baba.entity.Customer;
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
import com.baba.repository.CustomerRepository;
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
    private final CustomerRepository customerRepository;

    public WarehouseStockService(
            WarehouseStockRepository stockRepository,
            WarehouseRepository warehouseRepository,
            ProductRepository productRepository,
            InventoryMovementRepository movementRepository,
            CustomerPriceRepository customerPriceRepository,
            CustomerRepository customerRepository
    ) {
        this.stockRepository = stockRepository;
        this.warehouseRepository = warehouseRepository;
        this.productRepository = productRepository;
        this.movementRepository = movementRepository;
        this.customerPriceRepository = customerPriceRepository;
        this.customerRepository = customerRepository;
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
            return stocks.stream().map(stock -> convertToDTO(stock, null, null, null)).toList();
        }
        List<Long> productIds = stocks.stream().map(s -> s.getProduct().getId()).distinct().toList();
        Map<Long, InventoryMovement> latestPurchases = productIds.isEmpty() ? Map.of() :
                movementRepository.findPurchaseMovementsForWarehouse(warehouseId, productIds).stream()
                        .filter(m -> m.getInvoiceItem().getInvoice().getCustomer() != null)
                        .collect(Collectors.toMap(m -> m.getProduct().getId(),
                                Function.identity(), (first, later) -> first));
        List<Long> supplierIds = stocks.stream().map(s -> supplierId(s, latestPurchases.get(s.getProduct().getId())))
                .filter(id -> id != null).distinct().toList();
        Map<PriceKey, CustomerPrice> prices = supplierIds.isEmpty() ? Map.of() :
                customerPriceRepository.findByProductIdInAndCustomerIdIn(productIds, supplierIds).stream()
                        .filter(this::eligibleSupplierPrice)
                        .collect(Collectors.toMap(p -> new PriceKey(p.getProduct().getId(), p.getCustomer().getId()), Function.identity()));
        Map<Long, Customer> suppliers = supplierIds.isEmpty() ? Map.of() :
                customerRepository.findAllById(supplierIds).stream()
                        .collect(Collectors.toMap(Customer::getId, Function.identity()));
        return stocks.stream().map(stock -> {
            InventoryMovement latest = latestPurchases.get(stock.getProduct().getId());
            Long supplierId = supplierId(stock, latest);
            return convertToDTO(stock, prices.get(new PriceKey(stock.getProduct().getId(), supplierId)),
                    latest, supplierId == null ? null : suppliers.get(supplierId));
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<WarehouseStockDTO> getLowStockItems() {
        return stockRepository.findLowStockItems().stream().map(this::convertBasicToDTO).toList();
    }

    @Transactional(readOnly = true)
    public long countLowStockItems() {
        return stockRepository.countLowStockItems();
    }

    @Transactional
    public WarehouseStockDTO updateLowStockThreshold(Long stockId, BigDecimal threshold, Long version) {
        if (stockId == null || threshold == null || threshold.signum() < 0) {
            throw new BusinessRuleException("أدخل حد تنبيه صحيحًا لا يقل عن صفر.");
        }
        WarehouseStock stock = stockRepository.findByIdForUpdate(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        if (version == null || !version.equals(stock.getVersion())) {
            throw new BusinessRuleException("تغيرت بيانات المخزون. حدّث الصفحة ثم حاول مرة أخرى.");
        }
        stock.setLowStockThreshold(threshold);
        stockRepository.flush();
        return convertBasicToDTO(stock);
    }

    private WarehouseStockDTO convertBasicToDTO(WarehouseStock stock) {
        WarehouseStockDTO dto = new WarehouseStockDTO();
        dto.setId(stock.getId());
        dto.setWarehouseId(stock.getWarehouse().getId());
        dto.setWarehouseName(stock.getWarehouse().getName());
        dto.setProductId(stock.getProduct().getId());
        dto.setProductName(stock.getProduct().getName());
        dto.setProductCode(stock.getProduct().getCode());
        dto.setQuantity(stock.getQuantity());
        dto.setLowStockThreshold(stock.getLowStockThreshold());
        dto.setVersion(stock.getVersion());
        return dto;
    }

    public WarehouseStockDTO addProductToWarehouse(WarehouseStockDTO dto) {
        if (dto == null || dto.getWarehouseId() == null
                || dto.getProductId() == null || dto.getQuantity() == null) {
            throw new BusinessRuleException(
                    "Warehouse, product, and quantity are required"
            );
        }

        if (dto.getQuantity().signum() < 0) {
            throw new BusinessRuleException(
                    "Initial stock quantity cannot be negative"
            );
        }
        if (dto.getLowStockThreshold() != null && dto.getLowStockThreshold().signum() < 0) {
            throw new BusinessRuleException("Low stock threshold cannot be negative");
        }

        warehouseRepository.findByIdForUpdate(dto.getWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse not found: " + dto.getWarehouseId()));
        if (stockRepository.findByWarehouseIdAndProductId(
                dto.getWarehouseId(), dto.getProductId()).isPresent()) {
            throw new DuplicateResourceException(
                    "This product already has a stock record in this warehouse"
            );
        }

        WarehouseStock stock = convertToEntity(dto);
        WarehouseStock savedStock = stockRepository.save(stock);

        if (savedStock.getQuantity().signum() > 0) {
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
        if (dto.getQuantity().signum() < 0) {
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

        BigDecimal difference = dto.getQuantity().subtract(stock.getQuantity());
        if (dto.getLowStockThreshold() != null) {
            if (dto.getLowStockThreshold().signum() < 0) {
                throw new BusinessRuleException("Low stock threshold cannot be negative");
            }
            stock.setLowStockThreshold(dto.getLowStockThreshold());
        }
        if (difference.signum() != 0) {
            InventoryMovement adjustment = new InventoryMovement();
            adjustment.setProduct(stock.getProduct());
            adjustment.setWarehouse(stock.getWarehouse());
            adjustment.setType(difference.signum() > 0 ? MovementType.IN : MovementType.OUT);
            adjustment.setQuantity(difference.abs());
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

        if (stock.getQuantity().signum() != 0) {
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
        stock.setLowStockThreshold(dto.getLowStockThreshold() == null ? BigDecimal.ZERO : dto.getLowStockThreshold());
        return stock;
    }

    @Transactional(readOnly = true)
    public List<StockSupplierOption> getValuationSuppliers(Long stockId) {
        WarehouseStock stock = stockRepository.findById(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        Map<Long, BigDecimal> prices = customerPriceRepository.findByProductId(stock.getProduct().getId()).stream()
                .filter(this::eligibleSupplierPrice)
                .collect(Collectors.toMap(price -> price.getCustomer().getId(), CustomerPrice::getPrice));
        return customerRepository.findByCategoryAndIsVisibleTrue(CustomerCategory.BIG_WHOLESALE).stream()
                .map(supplier -> new StockSupplierOption(supplier.getId(), supplier.getName(), prices.get(supplier.getId())))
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
            Customer supplier = customerRepository.findById(supplierId)
                    .filter(customer -> customer.getCategory() == CustomerCategory.BIG_WHOLESALE && customer.isVisible())
                    .orElseThrow(() -> new BusinessRuleException("Supplier is not available for valuation"));
            stock.setValuationSupplierId(supplier.getId());
        }
        stockRepository.flush();
        return convertToDTO(stock);
    }

    private boolean eligibleSupplierPrice(CustomerPrice price) {
        return price.getCustomer().getCategory() == CustomerCategory.BIG_WHOLESALE
                && price.getCustomer().isVisible();
    }

    private record PriceKey(Long productId, Long supplierId) {}

    public record StockSupplierOption(Long supplierId, String supplierName, BigDecimal price) {}

    private Long supplierId(WarehouseStock stock, InventoryMovement latestPurchase) {
        return stock.getValuationSupplierId() != null ? stock.getValuationSupplierId()
                : latestPurchase == null ? null : latestPurchase.getInvoiceItem().getInvoice().getCustomer().getId();
    }

    public WarehouseStockDTO convertToDTO(WarehouseStock stock) {
        if (stock == null) return null;
        if (!CustomerPrivacyAccess.isAdmin()) return convertToDTO(stock, null, null, null);
        InventoryMovement latestPurchase = movementRepository.findPurchaseMovementsForWarehouse(
                stock.getWarehouse().getId(), List.of(stock.getProduct().getId())).stream()
                .filter(m -> m.getInvoiceItem().getInvoice().getCustomer() != null).findFirst().orElse(null);
        Long supplierId = stock.getValuationSupplierId();
        Customer supplier = supplierId == null ? null : customerRepository.findById(supplierId).orElse(null);
        CustomerPrice price = supplierId == null ? null :
                customerPriceRepository.findByCustomerIdAndProductId(
                        supplierId, stock.getProduct().getId())
                        .filter(this::eligibleSupplierPrice).orElse(null);
        return convertToDTO(stock, price, latestPurchase, supplier);
    }

    private WarehouseStockDTO convertToDTO(WarehouseStock stock, CustomerPrice price,
                                            InventoryMovement latestPurchase, Customer supplier) {
        WarehouseStockDTO dto = new WarehouseStockDTO();
        dto.setId(stock.getId());
        dto.setWarehouseId(stock.getWarehouse().getId());
        dto.setWarehouseName(stock.getWarehouse().getName());
        dto.setProductId(stock.getProduct().getId());
        dto.setProductName(stock.getProduct().getName());
        dto.setProductCode(stock.getProduct().getCode());
        dto.setQuantity(stock.getQuantity());
        dto.setLowStockThreshold(stock.getLowStockThreshold());
        dto.setVersion(stock.getVersion());
        if (!CustomerPrivacyAccess.isAdmin()) return dto;
        Long selectedSupplierId = stock.getValuationSupplierId();
        if (selectedSupplierId != null) {
            dto.setValuationSupplierId(selectedSupplierId);
            dto.setValuationSupplierName(supplier == null ? null : supplier.getName());
        }
        if (selectedSupplierId != null && price != null) {
            dto.setValuationSupplierId(price.getCustomer().getId());
            dto.setValuationSupplierName(price.getCustomer().getName());
            dto.setPurchaseUnitCost(price.getPrice());
            dto.setStockValue(price.getPrice().multiply(stock.getQuantity()));
            dto.setValuationStatus("VALUED");
        } else if (selectedSupplierId == null && latestPurchase != null) {
            BigDecimal purchasePrice = latestPurchase.getInvoiceItem().getUnitPrice();
            dto.setValuationSupplierId(latestPurchase.getInvoiceItem().getInvoice().getCustomer().getId());
            dto.setValuationSupplierName(latestPurchase.getInvoiceItem().getInvoice().getCustomer().getName());
            dto.setPurchaseUnitCost(purchasePrice);
            dto.setStockValue(purchasePrice.multiply(stock.getQuantity()));
            dto.setValuationStatus("VALUED");
        } else if (stock.getProduct().getPurchasePrice() != null
                && stock.getProduct().getPurchasePrice().signum() > 0) {
            BigDecimal manualPrice = stock.getProduct().getPurchasePrice();
            dto.setPurchaseUnitCost(manualPrice);
            dto.setStockValue(manualPrice.multiply(stock.getQuantity()));
            dto.setValuationStatus("MANUAL_PRICE");
        } else {
            dto.setValuationStatus(stock.getValuationSupplierId() == null ? "SUPPLIER_REQUIRED" : "PRICE_UNAVAILABLE");
        }
        return dto;
    }
}
