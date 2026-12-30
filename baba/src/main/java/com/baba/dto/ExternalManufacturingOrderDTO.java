package com.baba.dto;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

import com.baba.enums.ExternalManufacturingStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class ExternalManufacturingOrderDTO {
    private Long id;
    private String orderNumber;
    private String manufacturer;
    private Long sourceWarehouseId;
    private String sourceWarehouseName;
    private Long receivingWarehouseId;
    private String receivingWarehouseName;
    private LocalDate orderDate;
    private LocalDate expectedDeliveryDate;
    private ExternalManufacturingStatus status;
    @DecimalMin("0")
    private BigDecimal wastageQuantity = BigDecimal.ZERO;
    @Size(max = 1000, message = "Notes must not exceed 1000 characters")
    private String notes;
    private List<@Valid ExternalManufacturingLineDTO> materials = new ArrayList<>();
    private List<@Valid ExternalManufacturingLineDTO> products = new ArrayList<>();
    private List<@Valid ExternalManufacturingLineDTO> returns = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getOrderNumber() { return orderNumber; }
    public void setOrderNumber(String orderNumber) { this.orderNumber = orderNumber; }
    public String getManufacturer() { return manufacturer; }
    public void setManufacturer(String manufacturer) { this.manufacturer = manufacturer; }
    public Long getSourceWarehouseId() { return sourceWarehouseId; }
    public void setSourceWarehouseId(Long sourceWarehouseId) { this.sourceWarehouseId = sourceWarehouseId; }
    public String getSourceWarehouseName() { return sourceWarehouseName; }
    public void setSourceWarehouseName(String sourceWarehouseName) { this.sourceWarehouseName = sourceWarehouseName; }
    public Long getReceivingWarehouseId() { return receivingWarehouseId; }
    public void setReceivingWarehouseId(Long receivingWarehouseId) { this.receivingWarehouseId = receivingWarehouseId; }
    public String getReceivingWarehouseName() { return receivingWarehouseName; }
    public void setReceivingWarehouseName(String receivingWarehouseName) { this.receivingWarehouseName = receivingWarehouseName; }
    public LocalDate getOrderDate() { return orderDate; }
    public void setOrderDate(LocalDate orderDate) { this.orderDate = orderDate; }
    public LocalDate getExpectedDeliveryDate() { return expectedDeliveryDate; }
    public void setExpectedDeliveryDate(LocalDate expectedDeliveryDate) { this.expectedDeliveryDate = expectedDeliveryDate; }
    public ExternalManufacturingStatus getStatus() { return status; }
    public void setStatus(ExternalManufacturingStatus status) { this.status = status; }
    public BigDecimal getWastageQuantity() { return wastageQuantity; }
    public void setWastageQuantity(BigDecimal wastageQuantity) { this.wastageQuantity = wastageQuantity; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public List<ExternalManufacturingLineDTO> getMaterials() { return materials; }
    public void setMaterials(List<ExternalManufacturingLineDTO> materials) { this.materials = materials; }
    public List<ExternalManufacturingLineDTO> getProducts() { return products; }
    public void setProducts(List<ExternalManufacturingLineDTO> products) { this.products = products; }
    public List<ExternalManufacturingLineDTO> getReturns() { return returns; }
    public void setReturns(List<ExternalManufacturingLineDTO> returns) { this.returns = returns; }
}
