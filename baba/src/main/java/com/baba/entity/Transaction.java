package com.baba.entity;

import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or (not exists (select 1 from customers pc where pc.id = {alias}.customer_id and pc.admin_only = true) and not exists (select 1 from invoices pi join customers pc on pc.id = pi.customer_id where pi.id = {alias}.invoice_id and pc.admin_only = true)))", deduceAliasInjectionPoints=false)
@Entity
@Table(name = "transactions", indexes = {
        @Index(name = "idx_transactions_created", columnList = "created_at"),
        @Index(name = "idx_transactions_customer_created", columnList = "customer_id, created_at"),
        @Index(name = "idx_transactions_invoice", columnList = "invoice_id")
})
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne
    @JoinColumn(name = "invoice_id")
    private Invoice invoice;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private PaymentMethod paymentMethod;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal amount;

    @Column(precision = 30, scale = 10)
    private BigDecimal customerBalanceImpact;

    @Column
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(columnDefinition = "TEXT")
    private String reference;
    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(columnDefinition = "TEXT")
    private String paymentMethodDetails;

    @Column(columnDefinition = "TEXT")
    private String receiptFileName;

    @Column(columnDefinition = "TEXT")
    private String receiptContentType;

    public Transaction() {}

    public Long getId() { return id; }
    public Customer getCustomer() { return customer; }
    public Invoice getInvoice() { return invoice; }
    public TransactionType getType() { return type; }
    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getCustomerBalanceImpact() { return customerBalanceImpact; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getReference() { return reference; }
    public String getNotes() { return notes; }
    public String getPaymentMethodDetails() { return paymentMethodDetails; }
    public String getReceiptFileName() { return receiptFileName; }
    public String getReceiptContentType() { return receiptContentType; }

    public void setCustomer(Customer customer) {
        this.customer = customer;
    }
    public void setInvoice(Invoice invoice) {
        this.invoice = invoice;
    }
    public void setType(TransactionType type) { this.type = type; }
    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }
    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
    public void setCustomerBalanceImpact(BigDecimal customerBalanceImpact) {
        this.customerBalanceImpact = customerBalanceImpact;
    }
    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
    public void setReference(String reference) {
        this.reference = reference;
    }
    public void setNotes(String notes) { this.notes = notes; }
    public void setPaymentMethodDetails(String paymentMethodDetails) {
        this.paymentMethodDetails = paymentMethodDetails;
    }
    public void setReceiptFileName(String receiptFileName) {
        this.receiptFileName = receiptFileName;
    }
    public void setReceiptContentType(String receiptContentType) {
        this.receiptContentType = receiptContentType;
    }
}
