package com.baba.dto;

import java.math.BigDecimal;

public class CustomerPriceDTO {
    private Long id;

    private Long customerId;

    private Long productId;

    private BigDecimal price;

    private String customerName;
    private String productName;

    public Long getId() { return id; }
    public Long getCustomerId() { return customerId; }
    public Long getProductId() { return productId; }
    public BigDecimal getPrice() { return price; }
    public String getCustomerName() { return customerName; }
    public String getProductName() { return productName; }

    public void setId(Long id) { this.id = id; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public void setProductName(String productName) { this.productName = productName; }
}
