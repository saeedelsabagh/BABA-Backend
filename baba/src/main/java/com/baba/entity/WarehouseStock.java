package com.baba.entity;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

import jakarta.persistence.*;

@Entity
@Table(
        name = "warehouse_stock",
        uniqueConstraints = @UniqueConstraint(
                columnNames = {"warehouse_id", "product_id"}
        )
)
public class WarehouseStock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @DecimalMin("0")
    @Column(nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity = BigDecimal.ZERO;

    @DecimalMin("0")
    @Column(name = "low_stock_threshold", nullable = false, columnDefinition = "decimal(12,3) default 0")
    private BigDecimal lowStockThreshold = BigDecimal.ZERO;

    @Version
    private Long version;

    @Column(name = "valuation_supplier_id")
    private Long valuationSupplierId;

    public WarehouseStock() {}

    public Long getId() {
        return id;
    }

    public Warehouse getWarehouse() {
        return warehouse;
    }

    public Product getProduct() {
        return product;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getLowStockThreshold() { return lowStockThreshold; }
    public void setLowStockThreshold(BigDecimal value) { this.lowStockThreshold = value; }

    public Long getValuationSupplierId() { return valuationSupplierId; }
    public void setValuationSupplierId(Long value) { this.valuationSupplierId = value; }
    public Long getVersion() {
        return version;
    }

    public void setWarehouse(Warehouse warehouse) {
        this.warehouse = warehouse;
    }

    public void setProduct(Product product) {
        this.product = product;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }
}
