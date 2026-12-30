package com.baba.dto;

import jakarta.validation.constraints.DecimalMin;

import com.baba.enums.StockOperationType;
import java.math.BigDecimal;
import java.time.LocalDate;

public class StockReturnWasteDTO {
    private Long id;
    private String operationNumber;
    private StockOperationType type;
    private Long productId;
    private String productName;
    private String productCode;
    private String unit;
    private Long warehouseId;
    private String warehouseName;
    private Long invoiceItemId;
    private Long invoiceId;
    private String invoiceNumber;
    private Long customerId;
    private String customerName;
    private String customerDisplayName;
    private String invoiceType;
    private LocalDate invoiceDate;
    @DecimalMin("0")
    private BigDecimal invoiceItemQuantity;
    @DecimalMin("0")
    private BigDecimal returnedQuantity;
    private BigDecimal soldUnitPrice;
    private BigDecimal customerBalanceImpact;
    @DecimalMin(value = "0", inclusive = false)
    private BigDecimal quantity;
    private LocalDate operationDate;
    private BigDecimal unitCost;
    private BigDecimal totalValue;
    private String referenceNumber;
    private String notes;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getOperationNumber() { return operationNumber; }
    public void setOperationNumber(String operationNumber) { this.operationNumber = operationNumber; }
    public StockOperationType getType() { return type; }
    public void setType(StockOperationType type) { this.type = type; }
    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getProductCode() { return productCode; }
    public void setProductCode(String productCode) { this.productCode = productCode; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public Long getWarehouseId() { return warehouseId; }
    public void setWarehouseId(Long warehouseId) { this.warehouseId = warehouseId; }
    public String getWarehouseName() { return warehouseName; }
    public void setWarehouseName(String warehouseName) { this.warehouseName = warehouseName; }
    public Long getInvoiceItemId() { return invoiceItemId; }
    public void setInvoiceItemId(Long invoiceItemId) { this.invoiceItemId = invoiceItemId; }
    public Long getInvoiceId() { return invoiceId; }
    public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getCustomerDisplayName() { return customerDisplayName; }
    public void setCustomerDisplayName(String customerDisplayName) { this.customerDisplayName = customerDisplayName; }
    public String getInvoiceType() { return invoiceType; }
    public void setInvoiceType(String invoiceType) { this.invoiceType = invoiceType; }
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public void setInvoiceDate(LocalDate invoiceDate) { this.invoiceDate = invoiceDate; }
    public BigDecimal getInvoiceItemQuantity() { return invoiceItemQuantity; }
    public void setInvoiceItemQuantity(BigDecimal invoiceItemQuantity) { this.invoiceItemQuantity = invoiceItemQuantity; }
    public BigDecimal getReturnedQuantity() { return returnedQuantity; }
    public void setReturnedQuantity(BigDecimal returnedQuantity) { this.returnedQuantity = returnedQuantity; }
    public BigDecimal getSoldUnitPrice() { return soldUnitPrice; }
    public void setSoldUnitPrice(BigDecimal soldUnitPrice) { this.soldUnitPrice = soldUnitPrice; }
    public BigDecimal getCustomerBalanceImpact() { return customerBalanceImpact; }
    public void setCustomerBalanceImpact(BigDecimal customerBalanceImpact) { this.customerBalanceImpact = customerBalanceImpact; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public LocalDate getOperationDate() { return operationDate; }
    public void setOperationDate(LocalDate operationDate) { this.operationDate = operationDate; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public BigDecimal getTotalValue() { return totalValue; }
    public void setTotalValue(BigDecimal totalValue) { this.totalValue = totalValue; }
    public String getReferenceNumber() { return referenceNumber; }
    public void setReferenceNumber(String referenceNumber) { this.referenceNumber = referenceNumber; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}
