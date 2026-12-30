package com.baba.dto;

import java.math.BigDecimal;

public class ProductDTO {
    private Long id;

    private String name;

    private String code;

    private String description;

    private String unit;

    private BigDecimal purchasePrice;

    private BigDecimal wholesalePrice;

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getCode() { return code; }
    public String getDescription() { return description; }
    public String getUnit() { return unit; }
    public BigDecimal getPurchasePrice() { return purchasePrice; }
    public BigDecimal getWholesalePrice() { return wholesalePrice; }

    public void setId(Long id) { this.id = id; }
    public void setName(String name) { this.name = name; }
    public void setCode(String code) { this.code = code; }
    public void setDescription(String description) { this.description = description; }
    public void setUnit(String unit) { this.unit = unit; }
    public void setPurchasePrice(BigDecimal purchasePrice) { this.purchasePrice = purchasePrice; }
    public void setWholesalePrice(BigDecimal wholesalePrice) { this.wholesalePrice = wholesalePrice; }
}
