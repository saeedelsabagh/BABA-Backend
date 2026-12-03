package com.baba.Service;

import com.baba.dto.ReceiptDTO;
import com.baba.dto.PagedResponse;
import com.baba.entity.Customer;
import com.baba.entity.Invoice;
import com.baba.entity.Receipt;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ReceiptRepository;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional
public class ReceiptService {

    private final ReceiptRepository receiptRepository;
    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;

    public ReceiptService(
            ReceiptRepository receiptRepository,
            CustomerRepository customerRepository,
            InvoiceRepository invoiceRepository
    ) {
        this.receiptRepository = receiptRepository;
        this.customerRepository = customerRepository;
        this.invoiceRepository = invoiceRepository;
    }

    @Transactional(readOnly = true)
    public List<ReceiptDTO> getAllReceipts() {
        return receiptRepository.findAll().stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public PagedResponse<ReceiptDTO> getReceiptPage(int page, int size) {
        return PagedResponse.from(receiptRepository.findAll(receiptPageRequest(page, size))
                .map(this::convertToDTO));
    }

    @Transactional(readOnly = true)
    public List<ReceiptDTO> getCustomerReceipts(Long customerId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer not found: " + customerId);
        }
        return receiptRepository.findByCustomerId(customerId).stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public PagedResponse<ReceiptDTO> getCustomerReceiptPage(Long customerId, int page, int size) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer not found: " + customerId);
        }
        return PagedResponse.from(receiptRepository.findByCustomerId(customerId, receiptPageRequest(page, size))
                .map(this::convertToDTO));
    }

    private PageRequest receiptPageRequest(int page, int size) {
        return PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
    }

    public ReceiptDTO create(ReceiptDTO dto) {
        Receipt receipt = convertToEntity(dto);
        if (receiptRepository.existsByReceiptNumber(receipt.getReceiptNumber())) {
            throw new DuplicateResourceException(
                    "Receipt number already exists: " + receipt.getReceiptNumber()
            );
        }
        return convertToDTO(receiptRepository.save(receipt));
    }

    public ReceiptDTO update(Long receiptId, ReceiptDTO dto) {
        Receipt receipt = findReceipt(receiptId);
        Receipt updatedValues = convertToEntity(dto);

        receiptRepository.findByReceiptNumber(updatedValues.getReceiptNumber())
                .filter(existing -> !existing.getId().equals(receiptId))
                .ifPresent(existing -> {
                    throw new DuplicateResourceException(
                            "Receipt number already exists: " + updatedValues.getReceiptNumber()
                    );
                });

        receipt.setReceiptNumber(updatedValues.getReceiptNumber());
        receipt.setCustomer(updatedValues.getCustomer());
        receipt.setInvoice(updatedValues.getInvoice());
        receipt.setAmount(updatedValues.getAmount());
        receipt.setPaymentMethod(updatedValues.getPaymentMethod());
        receipt.setCreatedAt(dto.getCreatedAt() == null
                ? receipt.getCreatedAt()
                : dto.getCreatedAt());
        receipt.setNotes(updatedValues.getNotes());
        return convertToDTO(receiptRepository.save(receipt));
    }

    public void delete(Long receiptId) {
        receiptRepository.delete(findReceipt(receiptId));
    }

    public Receipt convertToEntity(ReceiptDTO dto) {
        if (dto == null || dto.getReceiptNumber() == null
                || dto.getReceiptNumber().isBlank() || dto.getCustomerId() == null
                || dto.getAmount() == null || dto.getAmount().signum() <= 0
                || dto.getPaymentMethod() == null) {
            throw new BusinessRuleException(
                    "Receipt number, customer, positive amount, and payment method are required"
            );
        }

        Customer customer = customerRepository.findById(dto.getCustomerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Customer not found: " + dto.getCustomerId()
                ));
        Invoice invoice = null;
        if (dto.getInvoiceId() != null) {
            invoice = invoiceRepository.findById(dto.getInvoiceId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Invoice not found: " + dto.getInvoiceId()
                    ));
            if (invoice.getCustomer() != null
                    && !invoice.getCustomer().getId().equals(customer.getId())) {
                throw new BusinessRuleException(
                        "Receipt customer does not match the invoice customer"
                );
            }
        }

        Receipt receipt = new Receipt();
        receipt.setReceiptNumber(dto.getReceiptNumber().trim());
        receipt.setCustomer(customer);
        receipt.setInvoice(invoice);
        receipt.setAmount(dto.getAmount());
        receipt.setPaymentMethod(dto.getPaymentMethod());
        receipt.setCreatedAt(dto.getCreatedAt() == null
                ? LocalDateTime.now()
                : dto.getCreatedAt());
        receipt.setNotes(dto.getNotes());
        return receipt;
    }

    public ReceiptDTO convertToDTO(Receipt receipt) {
        if (receipt == null) return null;

        ReceiptDTO dto = new ReceiptDTO();
        dto.setId(receipt.getId());
        dto.setReceiptNumber(receipt.getReceiptNumber());
        dto.setCustomerId(receipt.getCustomer().getId());
        dto.setCustomerName(receipt.getCustomer().getName());
        dto.setInvoiceId(receipt.getInvoice() == null ? null : receipt.getInvoice().getId());
        dto.setAmount(receipt.getAmount());
        dto.setPaymentMethod(receipt.getPaymentMethod());
        dto.setCreatedAt(receipt.getCreatedAt());
        dto.setNotes(receipt.getNotes());
        return dto;
    }

    private Receipt findReceipt(Long receiptId) {
        if (receiptId == null) {
            throw new BusinessRuleException("Receipt ID is required");
        }
        return receiptRepository.findById(receiptId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Receipt not found: " + receiptId
                ));
    }
}
