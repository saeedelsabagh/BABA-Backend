package com.baba.dto;


import java.math.BigDecimal;

public class InvoiceItemDTO {
    private Long id;

    private Long productId;

    private Long warehouseId;

    private Long invoiceId;
    private String productName;

    private BigDecimal quantity;

    // يرجع السعر المحسوب من الـ Backend؛ ما تعتمدش على قيمته لو جت في طلب إنشاء.
    private BigDecimal unitPrice;

    private BigDecimal discount = BigDecimal.ZERO;

    private BigDecimal lineTotal;

    private String notes;
    private BigDecimal returnedQuantity = BigDecimal.ZERO;

    public Long getId() {
        return id;
    }

    public Long getProductId() {
        return productId;
    }

    public Long getWarehouseId() {
        return warehouseId;
    }

    public Long getInvoiceId() {
        return invoiceId;
    }

    public String getProductName() {
        return productName;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getDiscount() {
        return discount;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }

    public String getNotes() { return notes; }
    public BigDecimal getReturnedQuantity() { return returnedQuantity; }

    public void setId(Long id) {
        this.id = id;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public void setWarehouseId(Long warehouseId) {
        this.warehouseId = warehouseId;
    }

    public void setInvoiceId(Long invoiceId) {
        this.invoiceId = invoiceId;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public void setDiscount(BigDecimal discount) {
        this.discount = discount;
    }

    public void setLineTotal(BigDecimal lineTotal) {
        this.lineTotal = lineTotal;
    }

    public void setNotes(String notes) { this.notes = notes; }
    public void setReturnedQuantity(BigDecimal returnedQuantity) { this.returnedQuantity = returnedQuantity; }
}
