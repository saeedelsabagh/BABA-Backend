package com.baba.entity;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "external_manufacturing_returns")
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

    @DecimalMin(value = "0", inclusive = false)
    @Column(nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity = BigDecimal.ZERO;

    @Column(nullable = false)
    private LocalDate returnDate = LocalDate.now();

    @Column(length = 1000)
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
