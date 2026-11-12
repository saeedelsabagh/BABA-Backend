package com.baba.dto;

import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class TransactionDTO {
    private Long id;
    private Long customerId;
    private Long invoiceId;

    @NotNull(message = "Transaction type is required")
    private TransactionType type;

    @NotNull(message = "Payment method is required")
    private PaymentMethod paymentMethod;

    @NotNull(message = "Amount is required")
    @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
    private BigDecimal amount;

    private LocalDateTime createdAt;

    @Size(max = 150, message = "Reference must not exceed 150 characters")
    private String reference;

    @Size(max = 1000, message = "Notes must not exceed 1000 characters")
    private String notes;

    private String customerName;

    @Size(max = 100, message = "Payment method details must not exceed 100 characters")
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
