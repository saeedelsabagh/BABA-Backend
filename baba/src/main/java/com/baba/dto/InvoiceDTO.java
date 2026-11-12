package com.baba.dto;

import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.InvoiceDirection;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class InvoiceDTO {
    private Long id;
    private String invoiceNumber;

    private Long customerId;

    private InvoiceType type;
    private InvoiceDirection direction;

    private InvoiceStatus status;
    private LocalDateTime createdAt;

    private BigDecimal subtotal;

    @NotNull(message = "Discount is required")
    @DecimalMin(value = "0.00", message = "Discount cannot be negative")
    private BigDecimal discount = BigDecimal.ZERO;

    private BigDecimal total;
    private BigDecimal paid = BigDecimal.ZERO;

    @Size(max = 1000, message = "Notes must not exceed 1000 characters")
    private String notes;

    @NotEmpty(message = "Invoice must contain at least one item")
    @Valid
    private List<InvoiceItemDTO> items = new ArrayList<>();

    private String customerName;

    public Long getId() { return id; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public Long getCustomerId() { return customerId; }
    public InvoiceType getType() { return type; }
    public InvoiceDirection getDirection() { return direction; }
    public InvoiceStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getDiscount() { return discount; }
    public BigDecimal getTotal() { return total; }
    public BigDecimal getPaid() { return paid; }
    public String getNotes() { return notes; }
    public List<InvoiceItemDTO> getItems() { return items; }
    public String getCustomerName() { return customerName; }

    public void setId(Long id) { this.id = id; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public void setType(InvoiceType type) { this.type = type; }
    public void setDirection(InvoiceDirection direction) { this.direction = direction; }
    public void setStatus(InvoiceStatus status) { this.status = status; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }
    public void setDiscount(BigDecimal discount) { this.discount = discount; }
    public void setTotal(BigDecimal total) { this.total = total; }
    public void setPaid(BigDecimal paid) { this.paid = paid; }
    public void setNotes(String notes) { this.notes = notes; }
    public void setItems(List<InvoiceItemDTO> items) { this.items = items; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
}
