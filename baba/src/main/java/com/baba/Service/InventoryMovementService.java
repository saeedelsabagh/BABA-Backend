package com.baba.Service;

import com.baba.dto.InventoryMovementDTO;
import com.baba.dto.PagedResponse;
import com.baba.entity.InventoryMovement;
import com.baba.entity.Product;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.MovementType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional
public class InventoryMovementService {

    private final InventoryMovementRepository movementRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository stockRepository;

    public InventoryMovementService(
            InventoryMovementRepository movementRepository,
            ProductRepository productRepository,
            WarehouseRepository warehouseRepository,
            WarehouseStockRepository stockRepository
    ) {
        this.movementRepository = movementRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockRepository = stockRepository;
    }

    @Transactional(readOnly = true)
    public List<InventoryMovementDTO> getAllMovements() {
        return movementRepository.findAll().stream()
                .map(this::convertToDTO)
                .toList();
    }

    public record MovementSummary(long total, long inCount, long outCount) {}

    @Transactional(readOnly = true)
    public PagedResponse<InventoryMovementDTO> getMovementPage(String keyword, Long warehouseId,
                                                                Long productId, MovementType type,
                                                                LocalDate fromDate, LocalDate toDate,
                                                                int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Page<InventoryMovementDTO> result = movementRepository.searchPage(
                keyword == null ? "" : keyword.trim(), warehouseId, productId, type,
                fromDate == null ? null : fromDate.atStartOfDay(),
                toDate == null ? null : toDate.plusDays(1).atStartOfDay(),
                PageRequest.of(safePage, safeSize,
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")))
        ).map(this::convertToDTO);
        return PagedResponse.from(result);
    }

    @Transactional(readOnly = true)
    public MovementSummary getMovementSummary(String keyword, Long warehouseId,
                                              Long productId, MovementType type,
                                              LocalDate fromDate, LocalDate toDate) {
        Object[] row = movementRepository.summarizePage(
                keyword == null ? "" : keyword.trim(), warehouseId, productId, type,
                fromDate == null ? null : fromDate.atStartOfDay(),
                toDate == null ? null : toDate.plusDays(1).atStartOfDay()).get(0);
        return new MovementSummary(((Number) row[0]).longValue(),
                ((Number) row[1]).longValue(), ((Number) row[2]).longValue());
    }

    @Transactional(readOnly = true)
    public List<InventoryMovementDTO> getWarehouseMovements(Long warehouseId) {
        if (warehouseId == null) {
            throw new BusinessRuleException("Warehouse ID is required");
        }
        if (!warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException("Warehouse not found: " + warehouseId);
        }
        return movementRepository.findByWarehouseId(warehouseId).stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<InventoryMovementDTO> getProductMovements(Long productId) {
        if (productId == null) {
            throw new BusinessRuleException("Product ID is required");
        }
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product not found: " + productId);
        }
        return movementRepository.findByProductId(productId).stream()
                .map(this::convertToDTO)
                .toList();
    }

    public InventoryMovementDTO create(InventoryMovementDTO dto) {
        InventoryMovement movement = convertToEntity(dto);
        // Outgoing (OUT, or a negative IN/ADJUSTMENT) must not exceed the
        // available quantity; checked before any stock change.
        validateNetStockDeductions(List.of(StockGuard.Leg.of(
                movement.getWarehouse(), movement.getProduct(),
                signedQuantity(movement.getType(), movement.getQuantity()))));
        WarehouseStock stock = findStockForUpdate(
                movement.getWarehouse().getId(),
                movement.getProduct().getId()
        );

        applyStockChange(stock, movement.getType(), movement.getQuantity());
        return convertToDTO(movementRepository.save(movement));
    }

    public InventoryMovementDTO update(Long movementId, InventoryMovementDTO dto) {
        InventoryMovement movement = findMovement(movementId);
        ensureManualMovement(movement);
        validateManualMovement(dto);

        if (dto == null) dto = new InventoryMovementDTO();
        if (dto.getProductId() == null) dto.setProductId(movement.getProduct().getId());
        if (dto.getWarehouseId() == null) dto.setWarehouseId(movement.getWarehouse().getId());
        if (dto.getType() == null) dto.setType(movement.getType());
        if (dto.getQuantity() == null) dto.setQuantity(movement.getQuantity());
        if (!movement.getProduct().getId().equals(dto.getProductId())
                || !movement.getWarehouse().getId().equals(dto.getWarehouseId())) {
            throw new BusinessRuleException(
                    "A movement cannot be moved to a different product or warehouse; delete it and add a new movement"
            );
        }

        BigDecimal oldDelta = signedQuantity(movement.getType(), movement.getQuantity());
        BigDecimal newDelta = signedQuantity(dto.getType(), dto.getQuantity());
        // Only the net correction is judged: re-saving the same outgoing
        // quantity (correction zero) or reducing it is never blocked,
        // while increasing it beyond the current availability is.
        BigDecimal correction = newDelta.subtract(oldDelta);
        validateNetStockDeductions(List.of(StockGuard.Leg.of(
                movement.getWarehouse(), movement.getProduct(), correction)));

        WarehouseStock stock = findStockForUpdate(
                movement.getWarehouse().getId(),
                movement.getProduct().getId()
        );
        stock.setQuantity(zero(stock.getQuantity()).add(correction));

        movement.setType(dto.getType() == null ? MovementType.IN : dto.getType());
        movement.setQuantity(dto.getQuantity() == null ? BigDecimal.ZERO : dto.getQuantity());
        movement.setCreatedAt(dto.getCreatedAt() == null
                ? movement.getCreatedAt()
                : dto.getCreatedAt());
        movement.setNotes(trimToNull(dto.getNotes()));
        return convertToDTO(movementRepository.save(movement));
    }

    public void delete(Long movementId) {
        InventoryMovement movement = findMovement(movementId);
        ensureManualMovement(movement);
        // Deleting an outgoing movement returns stock and is never
        // blocked; deleting an incoming one deducts and is checked.
        BigDecimal reverseDelta = signedQuantity(movement.getType(), movement.getQuantity()).negate();
        validateNetStockDeductions(List.of(StockGuard.Leg.of(
                movement.getWarehouse(), movement.getProduct(), reverseDelta)));
        WarehouseStock stock = findStockForUpdate(
                movement.getWarehouse().getId(),
                movement.getProduct().getId()
        );

        stock.setQuantity(zero(stock.getQuantity()).add(reverseDelta));

        movementRepository.delete(movement);
    }

    public InventoryMovement convertToEntity(InventoryMovementDTO dto) {
        validateManualMovement(dto);

        Product product = productRepository.findById(dto.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found: " + dto.getProductId()
                ));
        Warehouse warehouse = warehouseRepository.findById(dto.getWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse not found: " + dto.getWarehouseId()
                ));

        InventoryMovement movement = new InventoryMovement();
        movement.setProduct(product);
        movement.setWarehouse(warehouse);
        movement.setType(dto.getType() == null ? MovementType.IN : dto.getType());
        movement.setQuantity(dto.getQuantity() == null ? BigDecimal.ZERO : dto.getQuantity());
        movement.setCreatedAt(dto.getCreatedAt() == null
                ? LocalDateTime.now()
                : dto.getCreatedAt());
        movement.setNotes(trimToNull(dto.getNotes()));
        return movement;
    }

    public InventoryMovementDTO convertToDTO(InventoryMovement movement) {
        if (movement == null) return null;

        InventoryMovementDTO dto = new InventoryMovementDTO();
        dto.setId(movement.getId());
        dto.setProductId(movement.getProduct().getId());
        dto.setProductName(movement.getProduct().getName());
        dto.setWarehouseId(movement.getWarehouse().getId());
        dto.setWarehouseName(movement.getWarehouse().getName());
        dto.setInvoiceItemId(movement.getInvoiceItem() == null
                ? null
                : movement.getInvoiceItem().getId());
        dto.setType(movement.getType());
        dto.setQuantity(movement.getQuantity());
        dto.setCreatedAt(movement.getCreatedAt());
        dto.setNotes(movement.getNotes());
        return dto;
    }

    private void validateManualMovement(InventoryMovementDTO dto) {
        if (dto == null || dto.getProductId() == null || dto.getWarehouseId() == null) {
            throw new BusinessRuleException("Product and warehouse are required");
        }
    }

    private void ensureManualMovement(InventoryMovement movement) {
        if (movement.getNotes() != null
                && (movement.getNotes().startsWith("أمر تصنيع MO-")
                || movement.getNotes().startsWith("تعديل أمر التصنيع MO-")
                || movement.getNotes().startsWith("حذف أمر التصنيع MO-")
                || movement.getNotes().startsWith("إلغاء أمر التصنيع MO-")
                || movement.getNotes().startsWith("إعادة تفعيل أمر التصنيع MO-"))) {
            throw new BusinessRuleException("حركات التصنيع تُعدَّل أو تُعكس من أمر التصنيع فقط.");
        }
        if (movement.getNotes() != null
                && (movement.getNotes().startsWith("مرتجع مخزون ")
                || movement.getNotes().startsWith("تالف مخزون "))) {
            throw new BusinessRuleException(
                    "لا يمكن تعديل أو حذف حركة مرتبطة بعملية مرتجع أو تالف من شاشة حركات المخزون."
            );
        }
        if (movement.getInvoiceItem() != null) {
            throw new BusinessRuleException(
                    "Invoice movements cannot be edited or deleted directly"
            );
        }
    }

    /**
     * Locks each warehouse/stock row in key order and rejects a net
     * deduction above the available quantity before anything is applied.
     * A missing stock row means zero available and is not created here.
     */
    private void validateNetStockDeductions(List<StockGuard.Leg> legs) {
        for (StockGuard.Leg leg : StockGuard.aggregate(legs)) {
            Warehouse lockedWarehouse = warehouseRepository.findByIdForUpdate(leg.warehouseId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Warehouse not found: " + leg.warehouseId()));
            WarehouseStock stock = stockRepository
                    .findByWarehouseIdAndProductIdForUpdate(leg.warehouseId(), leg.productId())
                    .orElse(null);
            StockGuard.requireAvailable(
                    leg.withWarehouseName(lockedWarehouse.getName()),
                    stock == null ? BigDecimal.ZERO : zero(stock.getQuantity()));
        }
    }

    private void applyStockChange(WarehouseStock stock, MovementType type, BigDecimal quantity) {
        stock.setQuantity(zero(stock.getQuantity()).add(signedQuantity(type, quantity)));
    }

    private BigDecimal signedQuantity(MovementType type, BigDecimal quantity) {
        BigDecimal value = zero(quantity);
        if (type == MovementType.OUT) return value.negate();
        return value;
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private WarehouseStock findStockForUpdate(Long warehouseId, Long productId) {
        return stockRepository.findByWarehouseIdAndProductIdForUpdate(warehouseId, productId)
                .orElseGet(() -> {
                    Warehouse warehouse = warehouseRepository.findById(warehouseId)
                            .orElseThrow(() -> new ResourceNotFoundException("Warehouse not found: " + warehouseId));
                    Product product = productRepository.findById(productId)
                            .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
                    WarehouseStock stock = new WarehouseStock();
                    stock.setWarehouse(warehouse);
                    stock.setProduct(product);
                    stock.setQuantity(BigDecimal.ZERO);
                    return stockRepository.save(stock);
                });
    }

    private InventoryMovement findMovement(Long movementId) {
        if (movementId == null) {
            throw new BusinessRuleException("Movement ID is required");
        }
        return movementRepository.findByIdForUpdate(movementId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Inventory movement not found: " + movementId
                ));
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
