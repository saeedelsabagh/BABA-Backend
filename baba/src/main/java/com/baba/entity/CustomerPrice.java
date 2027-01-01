package com.baba.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or (not exists (select 1 from customers pc where pc.id = {alias}.customer_id and pc.admin_only = true)))", deduceAliasInjectionPoints=false)
@Entity
@Table(
        name = "customer_prices",
        uniqueConstraints = @UniqueConstraint(
                columnNames = {"customer_id", "product_id"}
        ),
        indexes = {
                @Index(name = "idx_customer_prices_product_customer", columnList = "product_id, customer_id")
        }
)
public class CustomerPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal price;

    public CustomerPrice() {}

    public Long getId() { return id; }
    public Customer getCustomer() { return customer; }
    public Product getProduct() { return product; }
    public BigDecimal getPrice() { return price; }

    public void setCustomer(Customer customer) {
        this.customer = customer;
    }
    public void setProduct(Product product) {
        this.product = product;
    }
    public void setPrice(BigDecimal price) { this.price = price; }
}