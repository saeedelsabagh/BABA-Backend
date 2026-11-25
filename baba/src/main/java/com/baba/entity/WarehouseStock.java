package com.baba.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Min;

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

    @Min(0)
    @Column(nullable = false)
    private int quantity = 0;

    @Min(0)
    @Column(name = "low_stock_threshold", nullable = false, columnDefinition = "integer default 0")
    private int lowStockThreshold = 0;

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

    public int getQuantity() {
        return quantity;
    }

    public int getLowStockThreshold() { return lowStockThreshold; }
    public void setLowStockThreshold(int value) { this.lowStockThreshold = value; }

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

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }
}
