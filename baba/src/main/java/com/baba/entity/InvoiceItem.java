package com.baba.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or (not exists (select 1 from invoices pi join customers pc on pc.id = pi.customer_id where pi.id = {alias}.invoice_id and pc.admin_only = true)))", deduceAliasInjectionPoints=false)
@Entity
@Table(name = "invoice_items")
public class InvoiceItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Invoice invoice;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private String productName;

    @DecimalMin(value = "0", inclusive = false)
    @Column(nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity = BigDecimal.ZERO;

    @NotNull
    @DecimalMin("0.0")
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @NotNull
    @DecimalMin("0.0")
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal discount = BigDecimal.ZERO;

    @NotNull
    @DecimalMin("0.0")
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal lineTotal;

    @Column(length = 1000)
    private String notes;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean active = true;

    @DecimalMin("0")
    @Column(nullable = false, columnDefinition = "decimal(12,3) default 0")
    private BigDecimal returnedQuantity = BigDecimal.ZERO;

    public InvoiceItem() {}

    public Long getId() {
        return id;
    }

    public Invoice getInvoice() {
        return invoice;
    }

    public Product getProduct() {
        return product;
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

    public boolean isActive() {
        return active;
    }

    public BigDecimal getReturnedQuantity() { return returnedQuantity; }

    public void setInvoice(Invoice invoice) {
        this.invoice = invoice;
    }

    public void setProduct(Product product) {
        this.product = product;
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

    public void setActive(boolean active) {
        this.active = active;
    }

    public void setReturnedQuantity(BigDecimal returnedQuantity) { this.returnedQuantity = returnedQuantity; }
}
