package com.baba.entity;


import java.math.BigDecimal;

import com.baba.enums.ExternalManufacturingStatus;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "external_manufacturing_orders", indexes = {
        @Index(name = "idx_ext_mfg_order_date", columnList = "order_date")
})
public class ExternalManufacturingOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 255)
    private String orderNumber;

    @Column(columnDefinition = "TEXT")
    private String manufacturer;

    @ManyToOne(optional = false)
    @JoinColumn(name = "source_warehouse_id", nullable = false)
    private Warehouse sourceWarehouse;

    @ManyToOne(optional = false)
    @JoinColumn(name = "receiving_warehouse_id", nullable = false)
    private Warehouse receivingWarehouse;

    @Column
    private LocalDate orderDate = LocalDate.now();

    private LocalDate expectedDeliveryDate;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private ExternalManufacturingStatus status = ExternalManufacturingStatus.IN_PROGRESS;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal wastageQuantity = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ExternalManufacturingMaterial> materials = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ExternalManufacturingProduct> products = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ExternalManufacturingReturn> returns = new ArrayList<>();

    public Long getId() { return id; }
    public String getOrderNumber() { return orderNumber; }
    public String getManufacturer() { return manufacturer; }
    public Warehouse getSourceWarehouse() { return sourceWarehouse; }
    public Warehouse getReceivingWarehouse() { return receivingWarehouse; }
    public LocalDate getOrderDate() { return orderDate; }
    public LocalDate getExpectedDeliveryDate() { return expectedDeliveryDate; }
    public ExternalManufacturingStatus getStatus() { return status; }
    public BigDecimal getWastageQuantity() { return wastageQuantity; }
    public String getNotes() { return notes; }
    public List<ExternalManufacturingMaterial> getMaterials() { return materials; }
    public List<ExternalManufacturingProduct> getProducts() { return products; }
    public List<ExternalManufacturingReturn> getReturns() { return returns; }

    public void setOrderNumber(String orderNumber) { this.orderNumber = orderNumber; }
    public void setManufacturer(String manufacturer) { this.manufacturer = manufacturer; }
    public void setSourceWarehouse(Warehouse sourceWarehouse) { this.sourceWarehouse = sourceWarehouse; }
    public void setReceivingWarehouse(Warehouse receivingWarehouse) { this.receivingWarehouse = receivingWarehouse; }
    public void setOrderDate(LocalDate orderDate) { this.orderDate = orderDate; }
    public void setExpectedDeliveryDate(LocalDate expectedDeliveryDate) { this.expectedDeliveryDate = expectedDeliveryDate; }
    public void setStatus(ExternalManufacturingStatus status) { this.status = status; }
    public void setWastageQuantity(BigDecimal wastageQuantity) { this.wastageQuantity = wastageQuantity; }
    public void setNotes(String notes) { this.notes = notes; }
}
