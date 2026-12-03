package com.baba.Service;

import com.baba.dto.TransactionDTO;
import com.baba.dto.PagedResponse;
import com.baba.entity.Customer;
import com.baba.entity.Invoice;
import com.baba.entity.Transaction;
import com.baba.enums.PaymentMethod;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.TransactionType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.TransactionRepository;
import com.baba.repository.InvoicePaymentSummaryProjection;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Arrays;
import java.util.Objects;

@Service
public class TransactionService {

    private static final long MAX_RECEIPT_SIZE = 10 * 1024 * 1024;

    private final TransactionRepository transactionRepository;
    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;
    private final EntityManager entityManager;
    private final Path receiptDirectory;

    public TransactionService(
            TransactionRepository transactionRepository,
            CustomerRepository customerRepository,
            InvoiceRepository invoiceRepository,
            EntityManager entityManager,
            @Value("${app.uploads.transactions-dir:uploads/transactions}") String receiptDirectory
    ) {
        this.transactionRepository = transactionRepository;
        this.customerRepository = customerRepository;
        this.invoiceRepository = invoiceRepository;
        this.entityManager = entityManager;
        this.receiptDirectory = Paths.get(receiptDirectory).toAbsolutePath().normalize();
    }

    @Transactional(readOnly = true)
    public List<TransactionDTO> getAllElectronicTransactions() {
        return transactionRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> getInvoicePaymentSummary() {
        Map<Long, BigDecimal> paidByInvoice = new LinkedHashMap<>();
        for (InvoicePaymentSummaryProjection row : transactionRepository.sumInvoiceNetPayments(
                TransactionType.incomingTypes(), TransactionType.outgoingTypes())) {
            paidByInvoice.put(row.getInvoiceId(), row.getPaid());
        }
        return paidByInvoice;
    }

    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> getInvoicePaymentSummary(List<Long> invoiceIds) {
        Map<Long, BigDecimal> paidByInvoice = new LinkedHashMap<>();
        if (invoiceIds == null || invoiceIds.isEmpty()) return paidByInvoice;
        for (InvoicePaymentSummaryProjection row : transactionRepository.sumInvoiceNetPaymentsByInvoiceIds(
                invoiceIds, TransactionType.incomingTypes(), TransactionType.outgoingTypes())) {
            paidByInvoice.put(row.getInvoiceId(), row.getPaid());
        }
        return paidByInvoice;
    }

    @Transactional(readOnly = true)
    public BigDecimal getInvoicePaymentSummary(Long customerId) {
        BigDecimal paid = transactionRepository.sumSaleInvoiceNetPaymentsByCustomer(
                customerId, TransactionType.incomingTypes());
        return paid == null ? BigDecimal.ZERO : paid;
    }

    @Transactional(readOnly = true)
    public PagedResponse<TransactionDTO> getElectronicTransactionPage(String keyword,
                                                                       PaymentMethod paymentMethod,
                                                                       Long customerId,
                                                                       LocalDate fromDate,
                                                                       LocalDate toDate,
                                                                       int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        LocalDateTime from = fromDate == null ? null : fromDate.atStartOfDay();
        LocalDateTime toExclusive = toDate == null ? null : toDate.plusDays(1).atStartOfDay();
        Page<TransactionDTO> result = transactionRepository.searchElectronicPage(
                keyword == null ? "" : keyword.trim(), paymentMethod, customerId,
                from, toExclusive,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")))
        ).map(this::convertToDTO);
        return PagedResponse.from(result);
    }

    @Transactional(readOnly = true)
    public PagedResponse<TransactionDTO> getCustomerTransactionPage(Long customerId,
                                                                     LocalDate fromDate, LocalDate toDate,
                                                                     int page, int size) {
        requireCustomer(customerId);
        LocalDateTime from = fromDate == null ? null : fromDate.atStartOfDay();
        LocalDateTime toExclusive = toDate == null ? null : toDate.plusDays(1).atStartOfDay();
        Page<TransactionDTO> result = transactionRepository.findCustomerPage(customerId, from, toExclusive,
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)),
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))))
                .map(this::convertToDTO);
        return PagedResponse.from(result);
    }

    public record CustomerTransactionSummary(long count, BigDecimal received, BigDecimal spent) {}

    @Transactional(readOnly = true)
    public CustomerTransactionSummary getCustomerTransactionSummary(Long customerId,
                                                                     LocalDate fromDate, LocalDate toDate) {
        requireCustomer(customerId);
        LocalDateTime from = fromDate == null ? null : fromDate.atStartOfDay();
        LocalDateTime toExclusive = toDate == null ? null : toDate.plusDays(1).atStartOfDay();
        Object[] row = transactionRepository.summarizeCustomerTransactions(customerId, from, toExclusive,
                TransactionType.incomingTypes(), TransactionType.outgoingTypes()).getFirst();
        return new CustomerTransactionSummary(((Number) row[0]).longValue(),
                (BigDecimal) row[1], (BigDecimal) row[2]);
    }

    private void requireCustomer(Long customerId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer not found with id: " + customerId);
        }
    }

    @Transactional(readOnly = true)
    public List<TransactionDTO> getInvoiceTransactions(Long invoiceId) {
        if (invoiceId == null) {
            throw new BusinessRuleException("Invoice ID is required");
        }
        if (!invoiceRepository.existsById(invoiceId)) {
            throw new ResourceNotFoundException("Invoice not found: " + invoiceId);
        }
        return transactionRepository.findByInvoiceId(invoiceId).stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional
    public TransactionDTO createElectronicTransaction(TransactionDTO request, MultipartFile receipt) {
        return saveTransaction(request, receipt);
    }

    @Transactional
    public TransactionDTO createCustomerTransaction(
            Long customerId,
            TransactionDTO request,
            MultipartFile receipt
    ) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        request.setCustomerId(customerId);
        return saveTransaction(request, receipt);
    }

    @Transactional
    public TransactionDTO createRetailTransaction(Long invoiceId, TransactionDTO request) {
        if (invoiceId == null || request == null) {
            throw new BusinessRuleException("Invoice and payment data are required");
        }
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Invoice not found with id: " + invoiceId
                ));
        if (invoice.getDirection() != InvoiceDirection.SALE
                || invoice.getType() != com.baba.enums.InvoiceType.SMALL_WHOLESALE
                || invoice.getCustomer() != null) {
            throw new BusinessRuleException(
                    "Anonymous payments can only be attached to retail invoices"
            );
        }
        if (request.getType() != TransactionType.INCOME) {
            throw new BusinessRuleException(
                    "Retail invoice payments must be recorded as income"
            );
        }
        request.setCustomerId(null);
        request.setInvoiceId(invoiceId);
        return saveTransaction(request, null);
    }

    @Transactional
    public TransactionDTO updateElectronicTransaction(
            Long transactionId,
            TransactionDTO request,
            MultipartFile receipt
    ) {
        if (request == null) {
            throw new BusinessRuleException("Transaction data is required");
        }
        return updateTransaction(transactionId, null, request, receipt);
    }

    @Transactional
    public TransactionDTO updateCustomerTransaction(
            Long customerId,
            Long transactionId,
            TransactionDTO request,
            MultipartFile receipt
    ) {
        if (customerId == null || request == null) {
            throw new BusinessRuleException("Customer and transaction data are required");
        }
        request.setCustomerId(customerId);
        return updateTransaction(transactionId, customerId, request, receipt);
    }

    @Transactional
    public void deleteElectronicTransaction(Long transactionId) {
        Transaction transaction = findTransaction(transactionId);
        deleteTransaction(transaction);
    }

    @Transactional
    public void deleteCustomerTransaction(Long customerId, Long transactionId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        Transaction transaction = findTransaction(transactionId);
        if (transaction.getCustomer() == null
                || !customerId.equals(transaction.getCustomer().getId())) {
            throw new ResourceNotFoundException(
                    "Transaction not found for customer: " + customerId
            );
        }
        deleteTransaction(transaction);
    }

    @Transactional
    public void deleteTransactionsForCustomer(Long customerId, List<Long> invoiceIds) {
        Map<Long, Transaction> relatedTransactions = new LinkedHashMap<>();
        for (Transaction transaction : transactionRepository.findByCustomerId(customerId)) {
            relatedTransactions.put(transaction.getId(), transaction);
        }
        for (Long invoiceId : invoiceIds) {
            for (Transaction transaction : transactionRepository.findByInvoiceId(invoiceId)) {
                relatedTransactions.put(transaction.getId(), transaction);
            }
        }

        List<String> receiptFiles = new java.util.ArrayList<>();
        List<Transaction> lockedTransactions = lockTransactions(relatedTransactions.keySet());
        Map<Long, Customer> lockedCustomers = lockCustomers(lockedTransactions.stream()
                .map(Transaction::getCustomer).filter(Objects::nonNull).map(Customer::getId)
                .filter(id -> !customerId.equals(id)).toArray(Long[]::new));
        for (Transaction transaction : lockedTransactions) {
            // This customer's balance disappears with the customer. Preserve any other
            // customer's balance effect if a payment was linked to one of these invoices.
            if (transaction.getCustomer() != null
                    && !customerId.equals(transaction.getCustomer().getId())) {
                reverseCustomerBalance(transaction, lockedCustomers.get(transaction.getCustomer().getId()));
            }
            if (transaction.getReceiptFileName() != null) {
                receiptFiles.add(transaction.getReceiptFileName());
            }
            transactionRepository.delete(transaction);
        }
        transactionRepository.flush();
        if (!receiptFiles.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    receiptFiles.forEach(TransactionService.this::deleteReceipt);
                }
            });
        }
    }

    @Transactional
    public void deleteTransactionsForInvoice(Long invoiceId) {
        List<Transaction> transactions = lockTransactions(transactionRepository.findByInvoiceId(invoiceId)
                .stream().map(Transaction::getId).toList());
        Map<Long, Customer> lockedCustomers = lockCustomers(transactions.stream()
                .map(Transaction::getCustomer).filter(Objects::nonNull).map(Customer::getId)
                .toArray(Long[]::new));
        List<String> receiptFiles = new java.util.ArrayList<>();
        for (Transaction transaction : transactions) {
            reverseCustomerBalance(transaction, lockedCustomers.get(
                    transaction.getCustomer() == null ? null : transaction.getCustomer().getId()));
            if (transaction.getReceiptFileName() != null) {
                receiptFiles.add(transaction.getReceiptFileName());
            }
            transactionRepository.delete(transaction);
        }
        transactionRepository.flush();
        if (!receiptFiles.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    receiptFiles.forEach(TransactionService.this::deleteReceipt);
                }
            });
        }
    }

    private TransactionDTO saveTransaction(TransactionDTO request, MultipartFile receipt) {
        if (request == null) {
            throw new BusinessRuleException("Transaction data is required");
        }
        Transaction transaction = convertToEntity(request);
        if (request.getPaymentMethod() == PaymentMethod.OTHER
                && transaction.getPaymentMethodDetails() == null) {
            throw new BusinessRuleException("Enter the name of the electronic wallet");
        }

        if (request.getCustomerId() != null) {
            Customer customer = lockCustomers(request.getCustomerId()).get(request.getCustomerId());
            transaction.setCustomer(customer);
        }

        if (request.getInvoiceId() != null) {
            Invoice invoice = invoiceRepository.findById(request.getInvoiceId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Invoice not found with id: " + request.getInvoiceId()
                    ));
            transaction.setInvoice(invoice);
        }
        validateAccountingType(transaction.getType(), transaction.getCustomer(), transaction.getInvoice());
        applyCustomerBalance(transaction, transaction.getCustomer());

        String storedFileName = null;
        if (receipt != null && !receipt.isEmpty()) {
            validateReceipt(receipt);
            storedFileName = storeReceipt(receipt);
            transaction.setReceiptFileName(storedFileName);
            transaction.setReceiptContentType(receipt.getContentType());
        }

        try {
            return convertToDTO(transactionRepository.saveAndFlush(transaction));
        } catch (RuntimeException exception) {
            deleteReceipt(storedFileName);
            throw exception;
        }
    }

    private TransactionDTO updateTransaction(
            Long transactionId,
            Long requiredCustomerId,
            TransactionDTO request,
            MultipartFile receipt
    ) {
        Transaction existing = findTransaction(transactionId);
        if (requiredCustomerId != null
                && (existing.getCustomer() == null
                || !requiredCustomerId.equals(existing.getCustomer().getId()))) {
            throw new ResourceNotFoundException(
                    "Transaction not found for customer: " + requiredCustomerId
            );
        }
        if (request.getPaymentMethod() == PaymentMethod.OTHER
                && (request.getPaymentMethodDetails() == null
                || request.getPaymentMethodDetails().isBlank())) {
            throw new BusinessRuleException("Enter the name of the electronic wallet");
        }

        Long oldCustomerId = existing.getCustomer() == null ? null : existing.getCustomer().getId();
        Map<Long, Customer> lockedCustomers = lockCustomers(oldCustomerId, request.getCustomerId());
        Customer newCustomer = lockedCustomers.get(request.getCustomerId());
        Invoice newInvoice = request.getInvoiceId() == null
                ? null
                : invoiceRepository.findById(request.getInvoiceId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Invoice not found with id: " + request.getInvoiceId()
                    ));
        validateAccountingType(request.getType(), newCustomer, newInvoice);

        Transaction updatedValues = convertToEntity(request);
        String oldReceiptFileName = existing.getReceiptFileName();
        String newReceiptFileName = null;
        if (receipt != null && !receipt.isEmpty()) {
            validateReceipt(receipt);
        }

        reverseCustomerBalance(existing, lockedCustomers.get(oldCustomerId));
        if (receipt != null && !receipt.isEmpty()) {
            newReceiptFileName = storeReceipt(receipt);
        }
        existing.setType(updatedValues.getType());
        existing.setPaymentMethod(updatedValues.getPaymentMethod());
        existing.setPaymentMethodDetails(updatedValues.getPaymentMethodDetails());
        existing.setAmount(updatedValues.getAmount());
        existing.setCreatedAt(request.getCreatedAt() == null
                ? existing.getCreatedAt()
                : request.getCreatedAt());
        existing.setReference(updatedValues.getReference());
        existing.setNotes(updatedValues.getNotes());
        existing.setCustomer(newCustomer);
        existing.setInvoice(newInvoice);
        applyCustomerBalance(existing, newCustomer);

        if (newReceiptFileName != null) {
            existing.setReceiptFileName(newReceiptFileName);
            existing.setReceiptContentType(receipt.getContentType());
        }

        try {
            TransactionDTO result = convertToDTO(transactionRepository.saveAndFlush(existing));
            if (newReceiptFileName != null) deleteReceipt(oldReceiptFileName);
            return result;
        } catch (RuntimeException exception) {
            deleteReceipt(newReceiptFileName);
            throw exception;
        }
    }

    private void deleteTransaction(Transaction transaction) {
        Long customerId = transaction.getCustomer() == null ? null : transaction.getCustomer().getId();
        reverseCustomerBalance(transaction, lockCustomers(customerId).get(customerId));
        String receiptFileName = transaction.getReceiptFileName();
        transactionRepository.delete(transaction);
        transactionRepository.flush();
        deleteReceipt(receiptFileName);
    }

    private void validateAccountingType(TransactionType type, Customer customer, Invoice invoice) {
        if (type == null) throw new BusinessRuleException("Transaction type is required");
        if (type != TransactionType.INCOME && type != TransactionType.EXPENSE && customer == null) {
            throw new BusinessRuleException("Choose a customer or supplier for this transaction type");
        }
        if (invoice == null) return;
        if (customer != null && invoice.getCustomer() != null
                && !customer.getId().equals(invoice.getCustomer().getId())) {
            throw new BusinessRuleException("Transaction customer does not match the invoice");
        }
        boolean supplierType = type == TransactionType.SUPPLIER_PAYMENT
                || type == TransactionType.SUPPLIER_REFUND || type == TransactionType.SUPPLIER_ADVANCE;
        boolean customerType = type == TransactionType.CUSTOMER_PAYMENT
                || type == TransactionType.CUSTOMER_REFUND || type == TransactionType.CUSTOMER_ADVANCE;
        if ((invoice.getDirection() == InvoiceDirection.PURCHASE && customerType)
                || (invoice.getDirection() == InvoiceDirection.SALE && supplierType)) {
            throw new BusinessRuleException("Transaction type does not match the invoice direction");
        }
    }

    private void applyCustomerBalance(Transaction transaction, Customer customer) {
        if (customer == null) {
            transaction.setCustomerBalanceImpact(BigDecimal.ZERO);
            return;
        }

        BigDecimal previousBalance = customer.getBalance();
        BigDecimal change = transaction.getType().isIncoming()
                ? transaction.getAmount().negate()
                : transaction.getAmount();
        BigDecimal updatedBalance = previousBalance.add(change).max(BigDecimal.ZERO);
        customer.setBalance(updatedBalance);
        transaction.setCustomerBalanceImpact(updatedBalance.subtract(previousBalance));
    }

    private void reverseCustomerBalance(Transaction transaction, Customer customer) {
        if (transaction.getCustomer() == null) return;
        BigDecimal impact = transaction.getCustomerBalanceImpact();
        if (impact == null) {
            throw new BusinessRuleException(
                    "This older transaction has no saved customer-balance impact; "
                            + "review it before editing or deleting it"
            );
        }
        customer.setBalance(customer.getBalance().subtract(impact));
    }

    private Transaction findTransaction(Long transactionId) {
        if (transactionId == null) {
            throw new BusinessRuleException("Transaction ID is required");
        }
        Transaction transaction = transactionRepository.findByIdForUpdate(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found: " + transactionId));
        entityManager.refresh(transaction, LockModeType.PESSIMISTIC_WRITE);
        return transaction;
    }

    private List<Transaction> lockTransactions(java.util.Collection<Long> ids) {
        List<Transaction> locked = new java.util.ArrayList<>();
        ids.stream().distinct().sorted().forEach(id -> transactionRepository.findByIdForUpdate(id)
                .ifPresent(transaction -> {
                    entityManager.refresh(transaction, LockModeType.PESSIMISTIC_WRITE);
                    locked.add(transaction);
                }));
        return locked;
    }

    private Map<Long, Customer> lockCustomers(Long... ids) {
        Map<Long, Customer> locked = new LinkedHashMap<>();
        entityManager.flush();
        Arrays.stream(ids).filter(Objects::nonNull).distinct().sorted().forEach(id -> {
            Customer customer = customerRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Customer not found with id: " + id));
            entityManager.refresh(customer, LockModeType.PESSIMISTIC_WRITE);
            locked.put(id, customer);
        });
        return locked;
    }

    @Transactional(readOnly = true)
    public ReceiptDownload getReceipt(Long transactionId) {
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Transaction not found with id: " + transactionId
                ));

        if (transaction.getReceiptFileName() == null) {
            throw new ResourceNotFoundException("This transaction has no receipt image");
        }

        Path file = receiptDirectory.resolve(transaction.getReceiptFileName()).normalize();
        if (!file.startsWith(receiptDirectory) || !Files.isRegularFile(file)) {
            throw new ResourceNotFoundException("Receipt image was not found");
        }

        return new ReceiptDownload(file, transaction.getReceiptContentType());
    }

    private void validateReceipt(MultipartFile receipt) {
        if (receipt.getSize() > MAX_RECEIPT_SIZE) {
            throw new BusinessRuleException("Receipt image must be 10 MB or smaller");
        }

        String contentType = receipt.getContentType();
        if (contentType == null || !List.of(
                "image/jpeg", "image/png", "image/webp", "image/gif"
        ).contains(contentType.toLowerCase())) {
            throw new BusinessRuleException("Receipt must be a JPEG, PNG, WEBP, or GIF image");
        }
    }

    private String storeReceipt(MultipartFile receipt) {
        String extension = switch (receipt.getContentType().toLowerCase()) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            case "image/gif" -> ".gif";
            default -> throw new BusinessRuleException("Unsupported receipt image type");
        };

        String fileName = UUID.randomUUID() + extension;
        Path file = receiptDirectory.resolve(fileName);
        try {
            Files.createDirectories(receiptDirectory);
            try (InputStream input = receipt.getInputStream()) {
                Files.copy(input, file);
            }
            return fileName;
        } catch (IOException exception) {
            deleteReceipt(fileName);
            throw new BusinessRuleException("Could not save the receipt image");
        }
    }

    private void deleteReceipt(String fileName) {
        if (fileName == null) return;
        try {
            Files.deleteIfExists(receiptDirectory.resolve(fileName));
        } catch (IOException ignored) {
            // Keep the original transaction error; a leftover file can be removed later.
        }
    }

    private TransactionDTO convertToDTO(Transaction transaction) {
        TransactionDTO dto = new TransactionDTO();
        dto.setId(transaction.getId());
        dto.setCustomerId(transaction.getCustomer() == null ? null : transaction.getCustomer().getId());
        dto.setCustomerName(transaction.getCustomer() == null ? null : transaction.getCustomer().getName());
        dto.setInvoiceId(transaction.getInvoice() == null ? null : transaction.getInvoice().getId());
        dto.setType(transaction.getType());
        dto.setPaymentMethod(transaction.getPaymentMethod());
        dto.setPaymentMethodDetails(transaction.getPaymentMethodDetails());
        dto.setAmount(transaction.getAmount());
        dto.setCreatedAt(transaction.getCreatedAt());
        dto.setReference(transaction.getReference());
        dto.setNotes(transaction.getNotes());
        if (transaction.getReceiptFileName() != null) {
            dto.setReceiptUrl("/api/transactions/" + transaction.getId() + "/receipt");
        }
        return dto;
    }

    private Transaction convertToEntity(TransactionDTO request) {
        if (request == null || request.getType() == null
                || request.getPaymentMethod() == null || request.getAmount() == null
                || request.getAmount().signum() <= 0) {
            throw new BusinessRuleException(
                    "Transaction type, payment method, and a positive amount are required"
            );
        }
        if (request.getType() != TransactionType.INCOME && request.getType() != TransactionType.EXPENSE) {
            throw new BusinessRuleException("استخدم استلمنا منه أو دفعنا له فقط.");
        }
        Transaction transaction = new Transaction();
        transaction.setType(request.getType());
        transaction.setPaymentMethod(request.getPaymentMethod());
        transaction.setPaymentMethodDetails(request.getPaymentMethod() == PaymentMethod.OTHER
                ? trimToNull(request.getPaymentMethodDetails()) : null);
        transaction.setAmount(request.getAmount());
        transaction.setCreatedAt(request.getCreatedAt() == null
                ? LocalDateTime.now()
                : request.getCreatedAt());
        transaction.setReference(trimToNull(request.getReference()));
        transaction.setNotes(trimToNull(request.getNotes()));
        return transaction;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    public record ReceiptDownload(Path path, String contentType) {}
}
