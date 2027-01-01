package com.baba.controller;

import com.baba.Service.InvoiceService;
import com.baba.Service.TransactionService;
import com.baba.dto.InvoiceDTO;
import com.baba.dto.InvoiceItemDTO;
import com.baba.dto.RetailInvoiceRequestDTO;
import com.baba.dto.TransactionDTO;
import com.baba.dto.PagedResponse;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.Map;

import java.util.List;

@RestController
public class InvoiceController {

    private final InvoiceService invoiceService;
    private final TransactionService transactionService;

    public InvoiceController(
            InvoiceService invoiceService,
            TransactionService transactionService
    ) {
        this.invoiceService = invoiceService;
        this.transactionService = transactionService;
    }

    @GetMapping("/api/invoices")
    public List<InvoiceDTO> getAllInvoices() {
        return invoiceService.getAllInvoices();
    }

    @GetMapping("/api/invoices/page")
    public PagedResponse<InvoiceDTO> getInvoicePage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(required = false) InvoiceType type,
            @RequestParam(required = false) InvoiceDirection direction,
            @RequestParam(defaultValue = "false") boolean excludeRetailSales,
            @RequestParam(defaultValue = "false") boolean excludeCancelled,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return invoiceService.getInvoicePage(keyword, status, type, direction, excludeRetailSales, excludeCancelled, customerId,
                fromDate, toDate, page, size);
    }

    @GetMapping("/api/invoices/summary-total")
    public InvoiceService.InvoiceSummaryTotal getInvoiceSummaryTotal(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(required = false) InvoiceType type,
            @RequestParam(required = false) InvoiceDirection direction,
            @RequestParam(defaultValue = "false") boolean excludeRetailSales,
            @RequestParam(defaultValue = "false") boolean excludeCancelled,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return invoiceService.getInvoiceSummaryTotal(keyword, status, type, direction,
                excludeRetailSales, excludeCancelled, customerId, fromDate, toDate);
    }

    @GetMapping("/api/customers/{customerId}/invoices/summary")
    public Map<String, Object> getCustomerInvoiceSummary(@PathVariable Long customerId) {
        return invoiceService.getCustomerInvoiceSummary(customerId);
    }

    @GetMapping("/api/invoices/payment-summary")
    public Map<Long, BigDecimal> getInvoicePaymentSummary() {
        return transactionService.getInvoicePaymentSummary();
    }

    @GetMapping("/api/invoices/{invoiceId}")
    public InvoiceDTO getInvoice(@PathVariable Long invoiceId) {
        return invoiceService.getInvoice(invoiceId);
    }

    @GetMapping("/api/customers/{customerId}/invoices")
    public List<InvoiceDTO> getCustomerInvoices(@PathVariable Long customerId) {
        return invoiceService.getCustomerInvoices(customerId);
    }

    @GetMapping("/api/invoices/{invoiceId}/transactions")
    public List<TransactionDTO> getInvoiceTransactions(@PathVariable Long invoiceId) {
        return transactionService.getInvoiceTransactions(invoiceId);
    }

    @PostMapping("/api/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    public InvoiceDTO createInvoice(@RequestBody(required = false) InvoiceDTO dto) {
        return invoiceService.create(dto);
    }

    @PostMapping("/api/invoices/retail")
    @ResponseStatus(HttpStatus.CREATED)
    public InvoiceDTO createRetailInvoice(
            @RequestBody(required = false) RetailInvoiceRequestDTO dto
    ) {
        return invoiceService.createRetailInvoice(dto);
    }

    @PutMapping("/api/invoices/{invoiceId}")
    public InvoiceDTO updateInvoice(
            @PathVariable Long invoiceId,
            @RequestBody(required = false) InvoiceDTO dto
    ) {
        return invoiceService.updateInvoice(invoiceId, dto);
    }

    @DeleteMapping("/api/invoices/{invoiceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteInvoice(@PathVariable Long invoiceId) {
        invoiceService.deleteInvoice(invoiceId);
    }

    @PostMapping("/api/invoices/{invoiceId}/confirm")
    public InvoiceDTO confirmInvoice(@PathVariable Long invoiceId) {
        return invoiceService.confirmInvoice(invoiceId);
    }

    @PostMapping("/api/invoices/{invoiceId}/cancel")
    public InvoiceDTO cancelInvoice(@PathVariable Long invoiceId) {
        return invoiceService.cancelInvoice(invoiceId);
    }

    @PutMapping("/api/invoices/{invoiceId}/items/{itemId}")
    public InvoiceDTO updateInvoiceItem(
            @PathVariable Long invoiceId,
            @PathVariable Long itemId,
            @RequestBody(required = false) InvoiceItemDTO dto
    ) {
        return invoiceService.updateInvoiceItem(invoiceId, itemId, dto);
    }

    @DeleteMapping("/api/invoices/{invoiceId}/items/{itemId}")
    public InvoiceDTO deleteInvoiceItem(
            @PathVariable Long invoiceId,
            @PathVariable Long itemId
    ) {
        return invoiceService.deleteInvoiceItem(invoiceId, itemId);
    }
}
