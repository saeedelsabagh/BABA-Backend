package com.baba.dto;

import com.baba.enums.PriceCategory;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public class ProductPriceDTO {
    private Long id;

    @NotNull(message = "Product ID is required")
    private Long productId;

    @NotNull(message = "Price category is required")
    private PriceCategory category;

    @NotNull(message = "Price is required")
    @DecimalMin(value = "0.00", message = "Price cannot be negative")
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
