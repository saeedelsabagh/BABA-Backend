package com.baba.controller;

import com.baba.Service.TransactionService;
import com.baba.dto.TransactionDTO;
import com.baba.dto.PagedResponse;
import com.baba.enums.PaymentMethod;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.List;
import java.time.LocalDate;

@RestController
public class TransactionController {

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @GetMapping("/api/transactions")
    public List<TransactionDTO> getAllElectronicTransactions() {
        return transactionService.getAllElectronicTransactions();
    }

    @GetMapping("/api/transactions/page")
    public PagedResponse<TransactionDTO> getElectronicTransactionPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) PaymentMethod paymentMethod,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return transactionService.getElectronicTransactionPage(keyword, paymentMethod, customerId,
                fromDate, toDate, page, size);
    }

    @GetMapping("/api/transactions/summary")
    public TransactionService.TransactionSummary getElectronicTransactionSummary(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) PaymentMethod paymentMethod,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return transactionService.getElectronicTransactionSummary(keyword, paymentMethod,
                customerId, fromDate, toDate);
    }

    @PostMapping(
            path = "/api/transactions",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionDTO createElectronicTransaction(
            @RequestPart(value = "transaction", required = false) TransactionDTO dto,
            @RequestPart(value = "receipt", required = false) MultipartFile receipt
    ) {
        return transactionService.createElectronicTransaction(dto, receipt);
    }

    @PutMapping(
            path = "/api/transactions/{transactionId}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public TransactionDTO updateElectronicTransaction(
            @PathVariable Long transactionId,
            @RequestPart(value = "transaction", required = false) TransactionDTO dto,
            @RequestPart(value = "receipt", required = false) MultipartFile receipt
    ) {
        return transactionService.updateElectronicTransaction(
                transactionId, dto, receipt
        );
    }

    @DeleteMapping("/api/transactions/{transactionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteElectronicTransaction(@PathVariable Long transactionId) {
        transactionService.deleteElectronicTransaction(transactionId);
    }

    @GetMapping("/api/customers/{customerId}/transactions")
    public PagedResponse<TransactionDTO> getCustomerTransactions(
            @PathVariable Long customerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return transactionService.getCustomerTransactionPage(customerId, fromDate, toDate, page, size);
    }

    @GetMapping("/api/customers/{customerId}/transactions/summary")
    public TransactionService.CustomerTransactionSummary getCustomerTransactionSummary(
            @PathVariable Long customerId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate) {
        return transactionService.getCustomerTransactionSummary(customerId, fromDate, toDate);
    }

    @PostMapping(
            path = "/api/customers/{customerId}/transactions",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionDTO createCustomerTransaction(
            @PathVariable Long customerId,
            @RequestPart(value = "transaction", required = false) TransactionDTO dto,
            @RequestPart(value = "receipt", required = false) MultipartFile receipt
    ) {
        return transactionService.createCustomerTransaction(
                customerId, dto, receipt
        );
    }

    @PutMapping(
            path = "/api/customers/{customerId}/transactions/{transactionId}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public TransactionDTO updateCustomerTransaction(
            @PathVariable Long customerId,
            @PathVariable Long transactionId,
            @RequestPart(value = "transaction", required = false) TransactionDTO dto,
            @RequestPart(value = "receipt", required = false) MultipartFile receipt
    ) {
        return transactionService.updateCustomerTransaction(
                customerId, transactionId, dto, receipt
        );
    }

    @DeleteMapping("/api/customers/{customerId}/transactions/{transactionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCustomerTransaction(
            @PathVariable Long customerId,
            @PathVariable Long transactionId
    ) {
        transactionService.deleteCustomerTransaction(customerId, transactionId);
    }

    @GetMapping("/api/transactions/{transactionId}/receipt")
    public ResponseEntity<Resource> getReceipt(@PathVariable Long transactionId) {
        TransactionService.ReceiptDownload receipt =
                transactionService.getReceipt(transactionId);
        Path path = receipt.path();
        MediaType contentType = receipt.contentType() == null
                ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(receipt.contentType());
        String fileName = path.getFileName().toString();

        return ResponseEntity.ok()
                .contentType(contentType)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(fileName).build().toString()
                )
                .body(new FileSystemResource(path));
    }
}
