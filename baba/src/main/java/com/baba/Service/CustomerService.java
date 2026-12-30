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
    public PagedResponse<CustomerDTO> getCustomerPage(String keyword, CustomerCategory category, boolean wholesaleOnly, boolean includeHidden,
                                                       int page, int size) {
        if (includeHidden && !com.baba.security.CustomerPrivacyAccess.isAdmin()) {
            throw new org.springframework.security.access.AccessDeniedException("Only admins can view hidden customers");
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Page<CustomerDTO> result = customerRepository.searchVisiblePage(
                keyword == null ? "" : keyword.trim(), category, wholesaleOnly, includeHidden,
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
        if (dto != null && dto.getBalance() != null) customer.setBalance(dto.getBalance());
        if (dto != null && dto.getVisible() != null) customer.setVisible(dto.getVisible());

        return convertToDTO(customerRepository.save(customer));
    }

    public void delete(Long customerId) {
        Customer customer = findCustomer(customerId);
        customer.setVisible(false);
        customerRepository.save(customer);
    }

    public CustomerDTO restore(Long customerId) {
        Customer customer = findCustomer(customerId);
        customer.setVisible(true);
        return convertToDTO(customerRepository.save(customer));
    }

    public Customer convertToEntity(CustomerDTO dto) {
        CustomerDTO values = dto == null ? new CustomerDTO() : dto;
        if (Boolean.TRUE.equals(values.getAdminOnly()) && !com.baba.security.CustomerPrivacyAccess.isAdmin())
            throw new org.springframework.security.access.AccessDeniedException("خيار العميل الخاص متاح للأدمن فقط.");
        Customer customer = new Customer();
        customer.setAdminOnly(Boolean.TRUE.equals(values.getAdminOnly()));
        customer.setName(values.getName() == null ? "" : values.getName().trim());
        customer.setPhone(values.getPhone());
        customer.setAddress(values.getAddress());
        customer.setCategory(values.getCategory() == null
                ? CustomerCategory.SMALL_WHOLESALE : values.getCategory());
        customer.setHasFixedPrices(values.getHasFixedPrices() == null
                ? customer.getCategory() == CustomerCategory.BIG_WHOLESALE
                : values.getHasFixedPrices());
        customer.setBankName(trimToNull(values.getBankName()));
        customer.setBankAccountNumber(trimToNull(values.getBankAccountNumber()));
        customer.setVodafoneCashNumber(trimToNull(values.getVodafoneCashNumber()));
        customer.setOrangeCashNumber(trimToNull(values.getOrangeCashNumber()));
        customer.setEtisalatCashNumber(trimToNull(values.getEtisalatCashNumber()));
        customer.setWePayNumber(trimToNull(values.getWePayNumber()));
        customer.setInstaPayAddress(trimToNull(values.getInstaPayAddress()));
        customer.setOtherWalletName(trimToNull(values.getOtherWalletName()));
        customer.setOtherWalletNumber(trimToNull(values.getOtherWalletNumber()));
        customer.setBalance(values.getBalance() == null ? BigDecimal.ZERO : values.getBalance());
        customer.setVisible(values.getVisible() == null || values.getVisible());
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
