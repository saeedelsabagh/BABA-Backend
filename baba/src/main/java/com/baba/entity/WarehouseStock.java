package com.baba.entity;


import java.math.BigDecimal;

import jakarta.persistence.*;

@Entity
@Table(
        name = "warehouse_stock",
        uniqueConstraints = @UniqueConstraint(
                columnNames = {"warehouse_id", "product_id"}
        ),
        indexes = {
                @Index(name = "idx_stock_product", columnList = "product_id"),
                @Index(name = "idx_stock_quantity_threshold", columnList = "quantity, low_stock_threshold")
        }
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

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal quantity = BigDecimal.ZERO;

    @Column(name = "low_stock_threshold", nullable = false, columnDefinition = "decimal(30,10) default 0")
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
