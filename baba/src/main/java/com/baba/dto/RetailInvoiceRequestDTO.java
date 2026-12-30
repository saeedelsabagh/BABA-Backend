package com.baba.dto;


import java.util.ArrayList;
import java.util.List;

public class RetailInvoiceRequestDTO {

    private InvoiceDTO invoice;

    private List<TransactionDTO> payments = new ArrayList<>();

    public InvoiceDTO getInvoice() { return invoice; }
    public List<TransactionDTO> getPayments() { return payments; }
    public void setInvoice(InvoiceDTO invoice) { this.invoice = invoice; }
    public void setPayments(List<TransactionDTO> payments) { this.payments = payments; }
}
