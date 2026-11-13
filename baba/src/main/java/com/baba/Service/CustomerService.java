package com.baba.Service;

import com.baba.dto.CustomerDTO;
import com.baba.dto.PagedResponse;
import com.baba.entity.Customer;
import com.baba.entity.Invoice;
import com.baba.entity.Receipt;
import com.baba.enums.CustomerCategory;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerRepository;
import com.baba.repository.CustomerPriceRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ReceiptRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@Transactional
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceService invoiceService;
    private final TransactionService transactionService;
    private final CustomerPriceRepository customerPriceRepository;
    private final ReceiptRepository receiptRepository;
    private final StockReturnWasteService stockReturnWasteService;
    private final JdbcTemplate jdbcTemplate;

    public CustomerService(
            CustomerRepository customerRepository,
            InvoiceRepository invoiceRepository,
            InvoiceService invoiceService,
            TransactionService transactionService,
            CustomerPriceRepository customerPriceRepository,
            ReceiptRepository receiptRepository,
            StockReturnWasteService stockReturnWasteService,
            JdbcTemplate jdbcTemplate
    ) {
        this.customerRepository = customerRepository;
        this.invoiceRepository = invoiceRepository;
        this.invoiceService = invoiceService;
        this.transactionService = transactionService;
        this.customerPriceRepository = customerPriceRepository;
        this.receiptRepository = receiptRepository;
        this.stockReturnWasteService = stockReturnWasteService;
        this.jdbcTemplate = jdbcTemplate;
    }

    public CustomerDTO create(CustomerDTO dto) {
        Customer savedCustomer = customerRepository.save(convertToEntity(dto));
        return convertToDTO(savedCustomer);
    }

    @Transactional(readOnly = true)
    public List<CustomerDTO> getAllCustomers() {
        return customerRepository.findByIsVisibleTrueOrderByNameAsc()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public PagedResponse<CustomerDTO> getCustomerPage(String keyword, CustomerCategory category, boolean wholesaleOnly,
                                                       int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Page<CustomerDTO> result = customerRepository.searchVisiblePage(
                keyword == null ? "" : keyword.trim(), category, wholesaleOnly,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.ASC, "name"))
        ).map(this::convertToDTO);
        return PagedResponse.from(result);
    }

    @Transactional(readOnly = true)
    public List<CustomerDTO> getHiddenCustomers() {
        return customerRepository.findByIsVisibleFalseOrderByNameAsc()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerDTO getCustomer(Long customerId) {
        return convertToDTO(findCustomer(customerId));
    }

    public CustomerDTO update(Long customerId, CustomerDTO dto) {
        Customer customer = findCustomer(customerId);
        Customer updatedValues = convertToEntity(dto);

        if(dto.getAdminOnly()!=null){
            if(!com.baba.security.CustomerPrivacyAccess.isAdmin())throw new org.springframework.security.access.AccessDeniedException("تغيير خصوصية العميل متاح للأدمن فقط.");
            customer.setAdminOnly(dto.getAdminOnly());
        }
        customer.setName(updatedValues.getName());
        customer.setPhone(updatedValues.getPhone());
        customer.setAddress(updatedValues.getAddress());
        customer.setCategory(updatedValues.getCategory());
        customer.setHasFixedPrices(updatedValues.hasFixedPrices());
        customer.setBankName(updatedValues.getBankName());
        customer.setBankAccountNumber(updatedValues.getBankAccountNumber());
        customer.setVodafoneCashNumber(updatedValues.getVodafoneCashNumber());
        customer.setOrangeCashNumber(updatedValues.getOrangeCashNumber());
        customer.setEtisalatCashNumber(updatedValues.getEtisalatCashNumber());
        customer.setWePayNumber(updatedValues.getWePayNumber());
        customer.setInstaPayAddress(updatedValues.getInstaPayAddress());
        customer.setOtherWalletName(updatedValues.getOtherWalletName());
        customer.setOtherWalletNumber(updatedValues.getOtherWalletNumber());

        return convertToDTO(customerRepository.save(customer));
    }

    public void delete(Long customerId) {
        Customer customer = findCustomer(customerId);
        List<Invoice> customerInvoices = invoiceRepository.findByCustomerId(customerId);
        List<Long> invoiceIds = customerInvoices.stream().map(Invoice::getId).toList();

        transactionService.deleteTransactionsForCustomer(customerId, invoiceIds);

        List<Receipt> receipts = new java.util.ArrayList<>(
                receiptRepository.findByCustomerId(customerId)
        );
        for (Long invoiceId : invoiceIds) {
            for (Receipt receipt : receiptRepository.findByInvoiceId(invoiceId)) {
                if (receipts.stream().noneMatch(existing -> existing.getId().equals(receipt.getId()))) {
                    receipts.add(receipt);
                }
            }
        }
        receiptRepository.deleteAll(receipts);
        receiptRepository.flush();

        customerPriceRepository.deleteAll(
                customerPriceRepository.findByCustomerId(customerId)
        );
        invoiceService.deleteInvoicesForCustomer(customerId);
        stockReturnWasteService.detachCustomer(customerId);
        jdbcTemplate.update("DELETE FROM accounting_entries WHERE customer_id = ?", customerId);
        customerRepository.delete(customer);
        customerRepository.flush();
    }

    public CustomerDTO restore(Long customerId) {
        Customer customer = findCustomer(customerId);
        customer.setVisible(true);
        return convertToDTO(customerRepository.save(customer));
    }

    public Customer convertToEntity(CustomerDTO dto) {
        if (dto == null || dto.getName() == null || dto.getName().isBlank()) {
            throw new BusinessRuleException("Customer name is required");
        }

        if (dto.getCategory() == null) {
            throw new BusinessRuleException("Customer category is required");
        }

        if (dto.getCategory() == CustomerCategory.SMALL_WHOLESALE) {
            throw new BusinessRuleException(
                    "Small customers use the separate retail invoice workflow"
            );
        }

        if(Boolean.TRUE.equals(dto.getAdminOnly()) && !com.baba.security.CustomerPrivacyAccess.isAdmin())throw new org.springframework.security.access.AccessDeniedException("خيار العميل الخاص متاح للأدمن فقط.");
        Customer customer = new Customer();
        customer.setAdminOnly(Boolean.TRUE.equals(dto.getAdminOnly()));
        customer.setName(dto.getName().trim());
        customer.setPhone(dto.getPhone());
        customer.setAddress(dto.getAddress());
        customer.setCategory(dto.getCategory());
        customer.setHasFixedPrices(
                dto.getCategory() == CustomerCategory.BIG_WHOLESALE
                        && (dto.getHasFixedPrices() == null || dto.getHasFixedPrices())
        );
        customer.setBankName(trimToNull(dto.getBankName()));
        customer.setBankAccountNumber(trimToNull(dto.getBankAccountNumber()));
        customer.setVodafoneCashNumber(trimToNull(dto.getVodafoneCashNumber()));
        customer.setOrangeCashNumber(trimToNull(dto.getOrangeCashNumber()));
        customer.setEtisalatCashNumber(trimToNull(dto.getEtisalatCashNumber()));
        customer.setWePayNumber(trimToNull(dto.getWePayNumber()));
        customer.setInstaPayAddress(trimToNull(dto.getInstaPayAddress()));
        customer.setOtherWalletName(trimToNull(dto.getOtherWalletName()));
        customer.setOtherWalletNumber(trimToNull(dto.getOtherWalletNumber()));

        // Balance and visibility are controlled by the backend.
        customer.setBalance(BigDecimal.ZERO);
        customer.setVisible(true);

        return customer;
    }

    public CustomerDTO convertToDTO(Customer customer) {
        if (customer == null) {
            return null;
        }

        CustomerDTO dto = new CustomerDTO();
        dto.setId(customer.getId());
        dto.setAdminOnly(customer.isAdminOnly());
        dto.setName(customer.getName());
        dto.setPhone(customer.getPhone());
        dto.setAddress(customer.getAddress());
        dto.setBankName(customer.getBankName());
        dto.setBankAccountNumber(customer.getBankAccountNumber());
        dto.setVodafoneCashNumber(customer.getVodafoneCashNumber());
        dto.setOrangeCashNumber(customer.getOrangeCashNumber());
        dto.setEtisalatCashNumber(customer.getEtisalatCashNumber());
        dto.setWePayNumber(customer.getWePayNumber());
        dto.setInstaPayAddress(customer.getInstaPayAddress());
        dto.setOtherWalletName(customer.getOtherWalletName());
        dto.setOtherWalletNumber(customer.getOtherWalletNumber());
        dto.setCategory(customer.getCategory());
        dto.setHasFixedPrices(customer.hasFixedPrices());
        dto.setBalance(customer.getBalance());
        dto.setVisible(customer.isVisible());
        return dto;
    }

    private Customer findCustomer(Long customerId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Customer not found: " + customerId
                ));
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
