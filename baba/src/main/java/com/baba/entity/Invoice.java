package com.baba.entity;

import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceType;
import com.baba.time.CairoTime;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or (not exists (select 1 from customers pc where pc.id = {alias}.customer_id and pc.admin_only = true)))", deduceAliasInjectionPoints=false)
@Entity
@Table(name = "invoices", indexes = {
        @Index(name = "idx_invoices_created", columnList = "created_at"),
        @Index(name = "idx_invoices_customer_created", columnList = "customer_id, created_at")
})
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(columnDefinition = "TEXT")
    private String invoiceNumber;

    @ManyToOne(optional = true)
    @JoinColumn(name = "customer_id", nullable = true)
    private Customer customer;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private InvoiceType type;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private InvoiceDirection direction = InvoiceDirection.SALE;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean useCustomerPrices = true;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private InvoiceStatus status = InvoiceStatus.DRAFT;

    @Column
    private LocalDateTime createdAt = CairoTime.now();

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal subtotal = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal discount = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal total = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    private String notes;

    public Invoice() {}

    public Long getId() { return id; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public Customer getCustomer() { return customer; }
    public InvoiceType getType() { return type; }
    public InvoiceDirection getDirection() {
        if (direction == null) return InvoiceDirection.SALE;
        if (direction == InvoiceDirection.PURCHASE
                && ((customer != null && (invoiceNumber == null || !invoiceNumber.startsWith("PUR-")))
                || (invoiceNumber != null
                && (invoiceNumber.startsWith("RET-")
                || invoiceNumber.startsWith("DEMO-RETAIL"))))) {
            return InvoiceDirection.SALE;
        }
        return direction;
    }
    public boolean isUseCustomerPrices() { return useCustomerPrices; }
    public InvoiceStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getDiscount() { return discount; }
    public BigDecimal getTotal() { return total; }
    public String getNotes() { return notes; }

    public void setInvoiceNumber(String invoiceNumber) {
        this.invoiceNumber = invoiceNumber;
    }
    public void setCustomer(Customer customer) {
        this.customer = customer;
    }
    public void setType(InvoiceType type) { this.type = type; }
    public void setDirection(InvoiceDirection direction) { this.direction = direction; }
    public void setUseCustomerPrices(boolean useCustomerPrices) { this.useCustomerPrices = useCustomerPrices; }
    public void setStatus(InvoiceStatus status) {
        this.status = status;
    }
    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }
    public void setDiscount(BigDecimal discount) {
        this.discount = discount;
    }
    public void setTotal(BigDecimal total) { this.total = total; }
    public void setNotes(String notes) { this.notes = notes; }
}
