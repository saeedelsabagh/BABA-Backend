package com.baba.entity;

import com.baba.enums.PriceCategory;
import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMin;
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
    @Column(nullable = false)
    private PriceCategory category;

    @DecimalMin("0.0")
    @Column(nullable = false, precision = 12, scale = 2)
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