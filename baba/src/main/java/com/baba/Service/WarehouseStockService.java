package com.baba.Service;

import com.baba.dto.PagedResponse;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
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
        return enrichWarehouseItems(warehouseId, stocks);
    }

    public record WarehouseItemsSummary(long itemCount, long inStockCount,
                                        BigDecimal stockValue, long unvaluedCount) {}

    @Transactional(readOnly = true)
    public PagedResponse<WarehouseStockDTO> getWarehouseItemsPage(Long warehouseId, String keyword,
                                                                  int page, int size) {
        if (warehouseId == null) {
            throw new BusinessRuleException("Warehouse ID is required");
        }
        if (!warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException("Warehouse not found: " + warehouseId);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Page<WarehouseStock> stockPage = stockRepository.searchWarehouseItemsPage(
                warehouseId, keyword == null ? "" : keyword.trim(),
                PageRequest.of(safePage, safeSize));
        // Same admin enrichment as getWarehouseItems, applied to this page only.
        List<WarehouseStockDTO> content = enrichWarehouseItems(warehouseId, stockPage.getContent());
        return PagedResponse.from(new PageImpl<>(content, stockPage.getPageable(),
                stockPage.getTotalElements()));
    }

    @Transactional(readOnly = true)
    public WarehouseItemsSummary getWarehouseItemsSummary(Long warehouseId) {
        // Reuses the exact valuation of getWarehouseItems over every item of
        // the warehouse; like the frontend cards, only rows with quantity
        // above zero count towards inStockCount, stockValue and
        // unvaluedCount (a row is unvalued when its stockValue is null).
        List<WarehouseStockDTO> items = getWarehouseItems(warehouseId);
        long inStockCount = 0;
        long unvaluedCount = 0;
        BigDecimal stockValue = BigDecimal.ZERO;
        for (WarehouseStockDTO item : items) {
            if (item.getQuantity() == null || item.getQuantity().signum() <= 0) continue;
            inStockCount++;
            if (item.getStockValue() == null) unvaluedCount++;
            else stockValue = stockValue.add(item.getStockValue());
        }
        return new WarehouseItemsSummary(items.size(), inStockCount, stockValue, unvaluedCount);
    }

    @Transactional(readOnly = true)
    public PagedResponse<WarehouseStockDTO> getLowStockPage(String keyword, Long warehouseId,
                                                            int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Page<WarehouseStockDTO> result = stockRepository.searchLowStockPage(
                keyword == null ? "" : keyword.trim(), warehouseId,
                PageRequest.of(safePage, safeSize)).map(this::convertBasicToDTO);
        return PagedResponse.from(result);
    }

    private List<WarehouseStockDTO> enrichWarehouseItems(Long warehouseId, List<WarehouseStock> stocks) {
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
        if (stockId == null) {
            throw new BusinessRuleException("Stock ID is required");
        }
        WarehouseStock stock = stockRepository.findByIdForUpdate(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        if (version != null && !version.equals(stock.getVersion())) {
            throw new BusinessRuleException("تغيرت بيانات المخزون. حدّث الصفحة ثم حاول مرة أخرى.");
        }
        stock.setLowStockThreshold(threshold == null ? BigDecimal.ZERO : threshold);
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

    // Direct stock entry: the quantity is set as entered (including
    // zero/negative/fractional values). This is not an outgoing
    // operation, so the available-quantity rule does not apply here.
    public WarehouseStockDTO addProductToWarehouse(WarehouseStockDTO dto) {
        if (dto == null || dto.getWarehouseId() == null || dto.getProductId() == null) {
            throw new BusinessRuleException("Warehouse and product are required");
        }
        if (dto.getQuantity() == null) dto.setQuantity(BigDecimal.ZERO);
        warehouseRepository.findByIdForUpdate(dto.getWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse not found: " + dto.getWarehouseId()));
        if (stockRepository.findByWarehouseIdAndProductId(
                dto.getWarehouseId(), dto.getProductId()).isPresent()) {
            throw new DuplicateResourceException("الصنف موجود بالفعل في هذا المخزن");
        }

        WarehouseStock stock = convertToEntity(dto);
        WarehouseStock savedStock = stockRepository.save(stock);

        if (savedStock.getQuantity().signum() != 0) {
            InventoryMovement movement = new InventoryMovement();
            movement.setProduct(savedStock.getProduct());
            movement.setWarehouse(savedStock.getWarehouse());
            movement.setType(savedStock.getQuantity().signum() > 0 ? MovementType.IN : MovementType.OUT);
            movement.setQuantity(savedStock.getQuantity().abs());
            movement.setCreatedAt(LocalDateTime.now());
            movement.setNotes("Initial stock added to warehouse");
            movementRepository.save(movement);
        }

        return convertToDTO(savedStock);
    }

    // Manual absolute correction of the recorded quantity, set exactly
    // as entered; not an outgoing operation, so the
    // available-quantity rule does not apply here either.
    public WarehouseStockDTO updateWarehouseStock(Long stockId, WarehouseStockDTO dto) {
        if (stockId == null) {
            throw new BusinessRuleException("Stock ID is required");
        }
        WarehouseStockDTO values = dto == null ? new WarehouseStockDTO() : dto;
        WarehouseStock stock = stockRepository.findByIdForUpdate(stockId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse stock not found: " + stockId
                ));

        dto = values;
        if (dto.getQuantity() == null) dto.setQuantity(stock.getQuantity());
        if (dto.getVersion() != null && !dto.getVersion().equals(stock.getVersion())) {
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
            stock.setQuantity(dto.getQuantity() == null ? BigDecimal.ZERO : dto.getQuantity());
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
        if (dto == null || dto.getWarehouseId() == null || dto.getProductId() == null) {
            throw new BusinessRuleException("Warehouse and product are required");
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
        stock.setQuantity(dto.getQuantity() == null ? BigDecimal.ZERO : dto.getQuantity());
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
        return customerRepository.findAll().stream()
                .map(supplier -> new StockSupplierOption(supplier.getId(), supplier.getName(), prices.get(supplier.getId())))
                .toList();
    }

    public WarehouseStockDTO setValuationSupplier(Long stockId, Long supplierId, Long version) {
        WarehouseStock stock = stockRepository.findByIdForUpdate(stockId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse stock not found: " + stockId));
        if (version != null && !version.equals(stock.getVersion())) {
            throw new BusinessRuleException("Stock changed after it was loaded; refresh it before editing");
        }
        if (supplierId == null) {
            stock.setValuationSupplierId(null);
        } else {
            Customer supplier = customerRepository.findById(supplierId)
                    .orElseThrow(() -> new ResourceNotFoundException("Customer not found: " + supplierId));
            stock.setValuationSupplierId(supplier.getId());
        }
        stockRepository.flush();
        return convertToDTO(stock);
    }

    private boolean eligibleSupplierPrice(CustomerPrice price) {
        return price.getCustomer() != null;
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
            dto.setStockValue(zero(price.getPrice()).multiply(zero(stock.getQuantity())));
            dto.setValuationStatus("VALUED");
        } else if (selectedSupplierId == null && latestPurchase != null) {
            BigDecimal purchasePrice = latestPurchase.getInvoiceItem().getUnitPrice();
            dto.setValuationSupplierId(latestPurchase.getInvoiceItem().getInvoice().getCustomer().getId());
            dto.setValuationSupplierName(latestPurchase.getInvoiceItem().getInvoice().getCustomer().getName());
            dto.setPurchaseUnitCost(purchasePrice);
            dto.setStockValue(zero(purchasePrice).multiply(zero(stock.getQuantity())));
            dto.setValuationStatus("VALUED");
        } else if (stock.getProduct().getPurchasePrice() != null) {
            BigDecimal manualPrice = stock.getProduct().getPurchasePrice();
            dto.setPurchaseUnitCost(manualPrice);
            dto.setStockValue(manualPrice.multiply(zero(stock.getQuantity())));
            dto.setValuationStatus("MANUAL_PRICE");
        } else {
            dto.setValuationStatus(stock.getValuationSupplierId() == null ? "SUPPLIER_REQUIRED" : "PRICE_UNAVAILABLE");
        }
        return dto;
    }
    private static BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
}
