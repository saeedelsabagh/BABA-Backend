package com.baba.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.ArrayList;
import java.util.List;

public class RetailInvoiceRequestDTO {

    @NotNull(message = "Invoice data is required")
    @Valid
    private InvoiceDTO invoice;

    @NotEmpty(message = "At least one payment is required")
    @Valid
    private List<TransactionDTO> payments = new ArrayList<>();

    public InvoiceDTO getInvoice() { return invoice; }
    public List<TransactionDTO> getPayments() { return payments; }
    public void setInvoice(InvoiceDTO invoice) { this.invoice = invoice; }
    public void setPayments(List<TransactionDTO> payments) { this.payments = payments; }
}
