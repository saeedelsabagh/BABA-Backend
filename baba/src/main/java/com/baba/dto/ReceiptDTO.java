package com.baba.dto;

import com.baba.enums.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ReceiptDTO {
    private Long id;
    private String receiptNumber;

    @NotNull(message = "Customer ID is required")
    private Long customerId;

    private Long invoiceId;

    @NotNull(message = "Amount is required")
    @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
    private BigDecimal amount;

    @NotNull(message = "Payment method is required")
    private PaymentMethod paymentMethod;

    private LocalDateTime createdAt;

    @Size(max = 1000, message = "Notes must not exceed 1000 characters")
    private String notes;

    private String customerName;

    public Long getId() { return id; }
    public String getReceiptNumber() { return receiptNumber; }
    public Long getCustomerId() { return customerId; }
    public Long getInvoiceId() { return invoiceId; }
    public BigDecimal getAmount() { return amount; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getNotes() { return notes; }
    public String getCustomerName() { return customerName; }

    public void setId(Long id) { this.id = id; }
    public void setReceiptNumber(String receiptNumber) { this.receiptNumber = receiptNumber; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public void setPaymentMethod(PaymentMethod paymentMethod) { this.paymentMethod = paymentMethod; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public void setNotes(String notes) { this.notes = notes; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
}
