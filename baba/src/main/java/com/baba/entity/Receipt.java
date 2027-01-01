package com.baba.entity;

import com.baba.enums.PaymentMethod;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or (not exists (select 1 from customers pc where pc.id = {alias}.customer_id and pc.admin_only = true) and not exists (select 1 from invoices pi join customers pc on pc.id = pi.customer_id where pi.id = {alias}.invoice_id and pc.admin_only = true)))", deduceAliasInjectionPoints=false)
@Entity
@Table(name = "receipts", indexes = {
        @Index(name = "idx_receipts_customer_created", columnList = "customer_id, created_at"),
        @Index(name = "idx_receipts_created", columnList = "created_at")
})
public class Receipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(columnDefinition = "TEXT")
    private String receiptNumber;

    @ManyToOne(optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne
    @JoinColumn(name = "invoice_id")
    private Invoice invoice;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private PaymentMethod paymentMethod;

    @Column
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(columnDefinition = "TEXT")
    private String notes;

    public Receipt() {}

    public Long getId() { return id; }
    public String getReceiptNumber() { return receiptNumber; }
    public Customer getCustomer() { return customer; }
    public Invoice getInvoice() { return invoice; }
    public BigDecimal getAmount() { return amount; }
    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getNotes() { return notes; }

    public void setReceiptNumber(String receiptNumber) {
        this.receiptNumber = receiptNumber;
    }
    public void setCustomer(Customer customer) {
        this.customer = customer;
    }
    public void setInvoice(Invoice invoice) {
        this.invoice = invoice;
    }
    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }
    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
    public void setNotes(String notes) { this.notes = notes; }
}
