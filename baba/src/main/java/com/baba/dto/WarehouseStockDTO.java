package com.baba.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public class WarehouseStockDTO {
    private Long id;

    @NotNull(message = "Warehouse ID is required")
    private Long warehouseId;

    @NotNull(message = "Product ID is required")
    private Long productId;

    @NotNull(message = "Quantity is required")
    @Min(value = 0, message = "Quantity cannot be negative")
    private Integer quantity;

    @Min(value = 0, message = "Low stock threshold cannot be negative")
    private Integer lowStockThreshold;

    // يرجع مع بيانات المخزون ويُرسل عند التحديث للتحقق من عدم تغيّره بالتزامن.
    private Long version;

    private String warehouseName;
    private String productName;
    private String productCode;

    @DecimalMin(value = "0.00", message = "Unit price cannot be negative")
    private BigDecimal unitPrice;
    private Long valuationSupplierId;
    private String valuationSupplierName;
    private BigDecimal purchaseUnitCost;
    private BigDecimal stockValue;
    private String valuationStatus;

    public Long getValuationSupplierId() { return valuationSupplierId; }
    public void setValuationSupplierId(Long value) { this.valuationSupplierId = value; }
    public String getValuationSupplierName() { return valuationSupplierName; }
    public void setValuationSupplierName(String value) { this.valuationSupplierName = value; }
    public BigDecimal getPurchaseUnitCost() { return purchaseUnitCost; }
    public void setPurchaseUnitCost(BigDecimal value) { this.purchaseUnitCost = value; }
    public BigDecimal getStockValue() { return stockValue; }
    public void setStockValue(BigDecimal value) { this.stockValue = value; }
    public String getValuationStatus() { return valuationStatus; }
    public void setValuationStatus(String value) { this.valuationStatus = value; }
    public Long getId() {
        return id;
    }

    public Long getWarehouseId() {
        return warehouseId;
    }

    public Long getProductId() {
        return productId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public Integer getLowStockThreshold() { return lowStockThreshold; }

    public Long getVersion() {
        return version;
    }

    public String getWarehouseName() {
        return warehouseName;
    }

    public String getProductName() {
        return productName;
    }

    public String getProductCode() {
        return productCode;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public void setWarehouseId(Long warehouseId) {
        this.warehouseId = warehouseId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public void setLowStockThreshold(Integer value) { this.lowStockThreshold = value; }

    public void setVersion(Long version) {
        this.version = version;
    }

    public void setWarehouseName(String warehouseName) {
        this.warehouseName = warehouseName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public void setProductCode(String productCode) {
        this.productCode = productCode;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }
}
