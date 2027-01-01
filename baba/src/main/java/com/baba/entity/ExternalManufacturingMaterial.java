package com.baba.entity;


import java.math.BigDecimal;

import jakarta.persistence.*;

@Entity
@Table(name = "external_manufacturing_materials", indexes = {
        @Index(name = "idx_ext_mfg_materials_order", columnList = "order_id")
})
public class ExternalManufacturingMaterial {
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
    private BigDecimal quantitySent = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    private String notes;

    public Long getId() { return id; }
    public ExternalManufacturingOrder getOrder() { return order; }
    public Product getProduct() { return product; }
    public Warehouse getWarehouse() { return warehouse; }
    public BigDecimal getQuantitySent() { return quantitySent; }
    public String getNotes() { return notes; }
    public void setOrder(ExternalManufacturingOrder order) { this.order = order; }
    public void setProduct(Product product) { this.product = product; }
    public void setWarehouse(Warehouse warehouse) { this.warehouse = warehouse; }
    public void setQuantitySent(BigDecimal quantitySent) { this.quantitySent = quantitySent; }
    public void setNotes(String notes) { this.notes = notes; }
}
