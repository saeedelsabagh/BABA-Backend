package com.baba.controller;

import com.baba.Service.ReceiptService;
import com.baba.dto.ReceiptDTO;
import com.baba.dto.PagedResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ReceiptController {

    private final ReceiptService receiptService;

    public ReceiptController(ReceiptService receiptService) {
        this.receiptService = receiptService;
    }

    @GetMapping("/api/receipts")
    public List<ReceiptDTO> getAllReceipts() {
        return receiptService.getAllReceipts();
    }

    @GetMapping("/api/receipts/page")
    public PagedResponse<ReceiptDTO> getReceiptPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return receiptService.getReceiptPage(page, size);
    }

    @GetMapping("/api/customers/{customerId}/receipts")
    public List<ReceiptDTO> getCustomerReceipts(@PathVariable Long customerId) {
        return receiptService.getCustomerReceipts(customerId);
    }

    @GetMapping("/api/customers/{customerId}/receipts/page")
    public PagedResponse<ReceiptDTO> getCustomerReceiptPage(
            @PathVariable Long customerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return receiptService.getCustomerReceiptPage(customerId, page, size);
    }

    @PostMapping("/api/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public ReceiptDTO createReceipt(@Valid @RequestBody ReceiptDTO dto) {
        return receiptService.create(dto);
    }

    @PutMapping("/api/receipts/{receiptId}")
    public ReceiptDTO updateReceipt(
            @PathVariable Long receiptId,
            @Valid @RequestBody ReceiptDTO dto
    ) {
        return receiptService.update(receiptId, dto);
    }

    @DeleteMapping("/api/receipts/{receiptId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteReceipt(@PathVariable Long receiptId) {
        receiptService.delete(receiptId);
    }
}
