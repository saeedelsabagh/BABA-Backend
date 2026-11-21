package com.baba.Service;

import com.baba.dto.InvoiceItemDTO;
import com.baba.entity.Invoice;
import com.baba.entity.InvoiceItem;
import com.baba.entity.InventoryMovement;
import com.baba.entity.Product;
import com.baba.enums.MovementType;
import com.baba.enums.InvoiceDirection;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
@Transactional
public class InvoiceItemService {

    private final ProductRepository productRepository;
    private final InvoiceRepository invoiceRepository;
    private final InventoryMovementRepository movementRepository;

    public InvoiceItemService(
            ProductRepository productRepository,
            InvoiceRepository invoiceRepository,
            InventoryMovementRepository movementRepository
    ) {
        this.productRepository = productRepository;
        this.invoiceRepository = invoiceRepository;
        this.movementRepository = movementRepository;
    }

    public InvoiceItem convertToEntity(InvoiceItemDTO dto) {
        if (dto == null || dto.getProductId() == null) {
            throw new BusinessRuleException("Product ID is required");
        }

        Product product = productRepository.findById(dto.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found: " + dto.getProductId()
                ));

        InvoiceItem item = new InvoiceItem();
        item.setProduct(product);
        item.setProductName(product.getName());
        item.setQuantity(dto.getQuantity() == null ? 0 : dto.getQuantity());
        item.setDiscount(dto.getDiscount() == null
                ? BigDecimal.ZERO
                : dto.getDiscount());
        item.setNotes(dto.getNotes());

        if (dto.getInvoiceId() != null) {
            Invoice invoice = invoiceRepository.findById(dto.getInvoiceId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Invoice not found: " + dto.getInvoiceId()
                    ));
            item.setInvoice(invoice);
        }

        // The backend calculates the applicable unit price and line total.
        return item;
    }

    public InvoiceItemDTO convertToDTO(InvoiceItem item) {
        if (item == null) {
            return null;
        }

        MovementType invoiceMovement = item.getInvoice().getDirection() == InvoiceDirection.PURCHASE
                ? MovementType.IN : MovementType.OUT;
        Long warehouseId = movementRepository.findByInvoiceItemIdOrderByCreatedAtDescIdDesc(item.getId())
                .stream()
                .filter(movement -> movement.getType() == invoiceMovement)
                .findFirst()
                .map(movement -> movement.getWarehouse().getId())
                .orElse(null);
        return convertToDTO(item, warehouseId);
    }

    public InvoiceItemDTO convertToDTO(InvoiceItem item, Long warehouseId) {
        if (item == null) {
            return null;
        }

        InvoiceItemDTO dto = new InvoiceItemDTO();
        dto.setId(item.getId());
        dto.setInvoiceId(item.getInvoice().getId());
        dto.setProductId(item.getProduct().getId());
        dto.setProductName(item.getProductName());
        dto.setQuantity(item.getQuantity());
        dto.setUnitPrice(item.getUnitPrice());
        dto.setDiscount(item.getDiscount());
        dto.setLineTotal(item.getLineTotal());
        dto.setNotes(item.getNotes());
        dto.setReturnedQuantity(item.getReturnedQuantity());
        dto.setWarehouseId(warehouseId);

        return dto;
    }
}
