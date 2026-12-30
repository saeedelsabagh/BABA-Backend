package com.baba.dto;

import com.baba.enums.PriceCategory;
import java.math.BigDecimal;

public class ProductPriceDTO {
    private Long id;

    private Long productId;

    private PriceCategory category;

    private BigDecimal price;

    private String productName;

    public Long getId() { return id; }
    public Long getProductId() { return productId; }
    public PriceCategory getCategory() { return category; }
    public BigDecimal getPrice() { return price; }
    public String getProductName() { return productName; }

    public void setId(Long id) { this.id = id; }
    public void setProductId(Long productId) { this.productId = productId; }
    public void setCategory(PriceCategory category) { this.category = category; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public void setProductName(String productName) { this.productName = productName; }
}
