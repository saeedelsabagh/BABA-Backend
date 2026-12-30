package com.baba.dto;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

import jakarta.validation.constraints.Size;

public class ExternalManufacturingLineDTO {
    private Long id;
    private Long productId;
    private String productName;
    private String unit;
    private Long warehouseId;
    private String warehouseName;
    @DecimalMin(value = "0", inclusive = false)
    private BigDecimal quantity;
    @DecimalMin(value = "0", inclusive = false)
    private BigDecimal expectedQuantity;
    @DecimalMin("0")
    private BigDecimal receivedQuantity;
    @DecimalMin("0")
    private BigDecimal remainingQuantity;
    private String date;
    @Size(max = 1000, message = "Notes must not exceed 1000 characters")
    private String notes;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public Long getWarehouseId() { return warehouseId; }
    public void setWarehouseId(Long warehouseId) { this.warehouseId = warehouseId; }
    public String getWarehouseName() { return warehouseName; }
    public void setWarehouseName(String warehouseName) { this.warehouseName = warehouseName; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getExpectedQuantity() { return expectedQuantity; }
    public void setExpectedQuantity(BigDecimal expectedQuantity) { this.expectedQuantity = expectedQuantity; }
    public BigDecimal getReceivedQuantity() { return receivedQuantity; }
    public void setReceivedQuantity(BigDecimal receivedQuantity) { this.receivedQuantity = receivedQuantity; }
    public BigDecimal getRemainingQuantity() { return remainingQuantity; }
    public void setRemainingQuantity(BigDecimal remainingQuantity) { this.remainingQuantity = remainingQuantity; }
    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}
