package com.baba.entity;


import java.math.BigDecimal;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "external_manufacturing_returns", indexes = {
        @Index(name = "idx_ext_mfg_returns_order", columnList = "order_id")
})
public class ExternalManufacturingReturn {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private ExternalManufacturingOrder order;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal quantity = BigDecimal.ZERO;

    @Column
    private LocalDate returnDate = LocalDate.now();

    @Column(columnDefinition = "TEXT")
    private String notes;

    public Long getId() { return id; }
    public ExternalManufacturingOrder getOrder() { return order; }
    public Product getProduct() { return product; }
    public Warehouse getWarehouse() { return warehouse; }
    public BigDecimal getQuantity() { return quantity; }
    public LocalDate getReturnDate() { return returnDate; }
    public String getNotes() { return notes; }
    public void setOrder(ExternalManufacturingOrder order) { this.order = order; }
    public void setProduct(Product product) { this.product = product; }
    public void setWarehouse(Warehouse warehouse) { this.warehouse = warehouse; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public void setReturnDate(LocalDate returnDate) { this.returnDate = returnDate; }
    public void setNotes(String notes) { this.notes = notes; }
}
