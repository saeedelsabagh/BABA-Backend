package com.baba.dto;


import java.math.BigDecimal;

import com.baba.enums.MovementType;

import java.time.LocalDateTime;

public class InventoryMovementDTO {
    private Long id;

    private Long productId;

    private Long warehouseId;

    // اختياري للحركات اليدوية، ويتحدد للحركة الناتجة عن بند فاتورة.
    private Long invoiceItemId;

    private MovementType type;

    private BigDecimal quantity;

    private LocalDateTime createdAt;

    private String notes;

    private String productName;
    private String warehouseName;

    public Long getId() {
        return id;
    }

    public Long getProductId() {
        return productId;
    }

    public Long getWarehouseId() {
        return warehouseId;
    }

    public Long getInvoiceItemId() {
        return invoiceItemId;
    }

    public MovementType getType() {
        return type;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getNotes() {
        return notes;
    }

    public String getProductName() {
        return productName;
    }

    public String getWarehouseName() {
        return warehouseName;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public void setWarehouseId(Long warehouseId) {
        this.warehouseId = warehouseId;
    }

    public void setInvoiceItemId(Long invoiceItemId) {
        this.invoiceItemId = invoiceItemId;
    }

    public void setType(MovementType type) {
        this.type = type;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public void setWarehouseName(String warehouseName) {
        this.warehouseName = warehouseName;
    }
}