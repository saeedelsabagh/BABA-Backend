package com.baba.dto;

import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class TransactionDTO {
    private Long id;
    private Long customerId;
    private Long invoiceId;

    private TransactionType type;

    private PaymentMethod paymentMethod;

    private BigDecimal amount;

    private LocalDateTime createdAt;

    private String reference;

    private String notes;

    private String customerName;

    private String paymentMethodDetails;
    private String receiptUrl;

    public Long getId() { return id; }
    public Long getCustomerId() { return customerId; }
    public Long getInvoiceId() { return invoiceId; }
    public TransactionType getType() { return type; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public BigDecimal getAmount() { return amount; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getReference() { return reference; }
    public String getNotes() { return notes; }
    public String getCustomerName() { return customerName; }
    public String getPaymentMethodDetails() { return paymentMethodDetails; }
    public String getReceiptUrl() { return receiptUrl; }

    public void setId(Long id) { this.id = id; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
    public void setType(TransactionType type) { this.type = type; }
    public void setPaymentMethod(PaymentMethod paymentMethod) { this.paymentMethod = paymentMethod; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public void setReference(String reference) { this.reference = reference; }
    public void setNotes(String notes) { this.notes = notes; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public void setPaymentMethodDetails(String paymentMethodDetails) {
        this.paymentMethodDetails = paymentMethodDetails;
    }
    public void setReceiptUrl(String receiptUrl) { this.receiptUrl = receiptUrl; }
}
