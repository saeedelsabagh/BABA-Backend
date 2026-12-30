package com.baba.dto;

import com.baba.enums.PaymentMethod;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ReceiptDTO {
    private Long id;
    private String receiptNumber;

    private Long customerId;

    private Long invoiceId;

    private BigDecimal amount;

    private PaymentMethod paymentMethod;

    private LocalDateTime createdAt;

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
