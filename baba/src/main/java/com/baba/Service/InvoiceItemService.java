package com.baba.Service;

import com.baba.dto.InvoiceItemDTO;
import com.baba.entity.Invoice;
import com.baba.entity.InvoiceItem;
import com.baba.entity.Product;
import com.baba.enums.InvoiceDirection;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
        item.setProductName(dto.getProductName() == null ? product.getName() : dto.getProductName());
        item.setQuantity(dto.getQuantity() == null ? BigDecimal.ZERO : dto.getQuantity());
        item.setDiscount(dto.getDiscount() == null
                ? BigDecimal.ZERO
                : dto.getDiscount());
        item.setNotes(dto.getNotes());
        item.setUnitPrice(dto.getUnitPrice() == null ? BigDecimal.ZERO : dto.getUnitPrice());
        item.setLineTotal(dto.getLineTotal() == null ? BigDecimal.ZERO : dto.getLineTotal());
        item.setReturnedQuantity(dto.getReturnedQuantity() == null
                ? BigDecimal.ZERO : dto.getReturnedQuantity());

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

        return convertToDTO(item, warehouseIds(List.of(item)).get(item.getId()));
    }

    public Map<Long, Long> warehouseIds(List<InvoiceItem> items) {
        if (items.isEmpty()) return Map.of();
        List<Long> saleIds = items.stream().filter(item -> item.getInvoice().getDirection() != InvoiceDirection.PURCHASE)
                .map(InvoiceItem::getId).toList();
        List<Long> purchaseIds = items.stream().filter(item -> item.getInvoice().getDirection() == InvoiceDirection.PURCHASE)
                .map(InvoiceItem::getId).toList();
        Map<Long, Long> result = new HashMap<>();
        for (Object[] row : movementRepository.findLatestWarehouseByInvoiceItemIds(
                saleIds.isEmpty() ? List.of(-1L) : saleIds,
                purchaseIds.isEmpty() ? List.of(-1L) : purchaseIds)) {
            result.put((Long) row[0], (Long) row[1]);
        }
        return result;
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
