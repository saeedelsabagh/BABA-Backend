package com.baba.entity;

import com.baba.enums.PriceCategory;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(
        name = "product_prices",
        uniqueConstraints = @UniqueConstraint(
                columnNames = {"product_id", "category"}
        )
)
public class ProductPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Enumerated(EnumType.STRING)
    @Column(length = 255) // varchar: part of unique(product_id, category), TEXT cannot be indexed
    private PriceCategory category;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal price;

    public ProductPrice() {}

    public Long getId() { return id; }
    public Product getProduct() { return product; }
    public PriceCategory getCategory() { return category; }
    public BigDecimal getPrice() { return price; }

    public void setProduct(Product product) {
        this.product = product;
    }
    public void setCategory(PriceCategory category) {
        this.category = category;
    }
    public void setPrice(BigDecimal price) { this.price = price; }
}