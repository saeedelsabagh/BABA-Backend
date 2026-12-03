package com.baba.Service;

import com.baba.dto.InventoryMovementDTO;
import com.baba.entity.InventoryMovement;
import com.baba.entity.Product;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.MovementType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.InsufficientStockException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

        if (!movement.getProduct().getId().equals(dto.getProductId())
                || !movement.getWarehouse().getId().equals(dto.getWarehouseId())) {
            throw new BusinessRuleException(
                    "A movement cannot be moved to a different product or warehouse; delete it and add a new movement"
            );
        }

        WarehouseStock stock = findStockForUpdate(
                movement.getWarehouse().getId(),
                movement.getProduct().getId()
        );
        int oldDelta = signedQuantity(movement.getType(), movement.getQuantity());
        int newDelta = signedQuantity(dto.getType(), dto.getQuantity());
        int correction = newDelta - oldDelta;

        if (correction > 0) {
            stock.setQuantity(stock.getQuantity() + correction);
        } else if (correction < 0) {
            int quantityToRemove = -correction;
            if (stock.getQuantity() < quantityToRemove) {
                throw new InsufficientStockException(
                        movement.getProduct().getId(),
                        movement.getWarehouse().getId(),
                        quantityToRemove,
                        stock.getQuantity()
                );
            }
            stock.setQuantity(stock.getQuantity() - quantityToRemove);
        }

        movement.setType(dto.getType());
        movement.setQuantity(dto.getQuantity());
        movement.setCreatedAt(dto.getCreatedAt() == null
                ? movement.getCreatedAt()
                : dto.getCreatedAt());
        movement.setNotes(trimToNull(dto.getNotes()));
        return convertToDTO(movementRepository.save(movement));
    }

    public void delete(Long movementId) {
        InventoryMovement movement = findMovement(movementId);
        ensureManualMovement(movement);
        WarehouseStock stock = findStockForUpdate(
                movement.getWarehouse().getId(),
                movement.getProduct().getId()
        );

        int reverseDelta = -signedQuantity(movement.getType(), movement.getQuantity());
        if (reverseDelta > 0) {
            stock.setQuantity(stock.getQuantity() + reverseDelta);
        } else if (reverseDelta < 0) {
            int quantityToRemove = -reverseDelta;
            if (stock.getQuantity() < quantityToRemove) {
                throw new BusinessRuleException(
                        "This movement cannot be deleted because the added stock has already been used"
                );
            }
            stock.setQuantity(stock.getQuantity() - quantityToRemove);
        }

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
        movement.setType(dto.getType());
        movement.setQuantity(dto.getQuantity());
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
        if (dto == null || dto.getProductId() == null || dto.getWarehouseId() == null
                || dto.getType() == null || dto.getQuantity() == null) {
            throw new BusinessRuleException(
                    "Product, warehouse, movement type, and quantity are required"
            );
        }
        if (dto.getQuantity() < 1) {
            throw new BusinessRuleException("Movement quantity must be positive");
        }
        if (dto.getType() == MovementType.ADJUSTMENT) {
            throw new BusinessRuleException(
                    "Choose IN or OUT for a manual stock movement"
            );
        }
        if (dto.getInvoiceItemId() != null) {
            throw new BusinessRuleException(
                    "Invoice movements are managed by the invoice service"
            );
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
        if (movement.getType() == MovementType.ADJUSTMENT) {
            throw new BusinessRuleException(
                    "Adjustment movements cannot be edited or deleted directly"
            );
        }
    }

    private void applyStockChange(WarehouseStock stock, MovementType type, int quantity) {
        if (type == MovementType.IN) {
            stock.setQuantity(stock.getQuantity() + quantity);
            return;
        }
        if (stock.getQuantity() < quantity) {
            throw new InsufficientStockException(
                    stock.getProduct().getId(),
                    stock.getWarehouse().getId(),
                    quantity,
                    stock.getQuantity()
            );
        }
        stock.setQuantity(stock.getQuantity() - quantity);
    }

    private int signedQuantity(MovementType type, int quantity) {
        return type == MovementType.IN ? quantity : -quantity;
    }

    private WarehouseStock findStockForUpdate(Long warehouseId, Long productId) {
        return stockRepository.findByWarehouseIdAndProductIdForUpdate(warehouseId, productId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Stock record not found for product " + productId
                                + " in warehouse " + warehouseId
                ));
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
