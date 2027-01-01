package com.baba.entity;


import java.math.BigDecimal;

import com.baba.enums.MovementType;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or (not exists (select 1 from invoice_items pii join invoices pi on pi.id = pii.invoice_id join customers pc on pc.id = pi.customer_id where pii.id = {alias}.invoice_item_id and pc.admin_only = true)))", deduceAliasInjectionPoints=false)
@Entity
@Table(name = "inventory_movements", indexes = {
        @Index(name = "idx_movements_created", columnList = "created_at"),
        @Index(name = "idx_movements_warehouse_created", columnList = "warehouse_id, created_at"),
        @Index(name = "idx_movements_product_created", columnList = "product_id, created_at"),
        @Index(name = "idx_movements_invoice_item", columnList = "invoice_item_id")
})
public class InventoryMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @ManyToOne
    @JoinColumn(name = "invoice_item_id")
    private InvoiceItem invoiceItem;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private MovementType type;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal quantity = BigDecimal.ZERO;

    @Column
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(columnDefinition = "TEXT")
    private String notes;

    public InventoryMovement() {}

    public Long getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public Warehouse getWarehouse() {
        return warehouse;
    }

    public InvoiceItem getInvoiceItem() {
        return invoiceItem;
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

    public void setProduct(Product product) {
        this.product = product;
    }

    public void setWarehouse(Warehouse warehouse) {
        this.warehouse = warehouse;
    }

    public void setInvoiceItem(InvoiceItem invoiceItem) {
        this.invoiceItem = invoiceItem;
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
}
