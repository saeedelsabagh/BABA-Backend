package com.baba.controller;

import com.baba.Service.CustomerService;
import com.baba.Service.CustomerLedgerService;
import com.baba.dto.CustomerDTO;
import com.baba.dto.PagedResponse;
import com.baba.enums.CustomerCategory;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(CustomerController.class);
    private final CustomerService customerService;
    private final CustomerLedgerService customerLedgerService;

    public CustomerController(CustomerService customerService, CustomerLedgerService customerLedgerService) {
        this.customerService = customerService;
        this.customerLedgerService = customerLedgerService;
    }

    @GetMapping("/{customerId}/ledger")
    public List<CustomerLedgerService.Entry> getCustomerLedger(@PathVariable Long customerId) {
        return customerLedgerService.forCustomer(customerId);
    }

    @GetMapping("/{customerId}/ledger/page")
    public CustomerLedgerService.LedgerPage getCustomerLedgerPage(
            @PathVariable Long customerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) String keyword) {
        try {
            return customerLedgerService.forCustomerPage(customerId, page, size, keyword);
        } catch (RuntimeException exception) {
            log.error("Customer ledger page failed for customer {}", customerId, exception);
            throw exception;
        }
    }

    @GetMapping
    public List<CustomerDTO> getAllCustomers() {
        return customerService.getAllCustomers();
    }

    @GetMapping("/page")
    public PagedResponse<CustomerDTO> getCustomerPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) CustomerCategory category,
            @RequestParam(defaultValue = "false") boolean wholesaleOnly,
            @RequestParam(defaultValue = "false") boolean includeHidden
    ) {
        return customerService.getCustomerPage(keyword, category, wholesaleOnly, includeHidden, page, size);
    }

    @GetMapping("/hidden")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public List<CustomerDTO> getHiddenCustomers() {
        return customerService.getHiddenCustomers();
    }

    @GetMapping("/{customerId}")
    public CustomerDTO getCustomer(@PathVariable Long customerId) {
        return customerService.getCustomer(customerId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerDTO createCustomer(@Valid @RequestBody CustomerDTO dto) {
        return customerService.create(dto);
    }

    @PutMapping("/{customerId}")
    public CustomerDTO updateCustomer(
            @PathVariable Long customerId,
            @Valid @RequestBody CustomerDTO dto
    ) {
        return customerService.update(customerId, dto);
    }

    @DeleteMapping("/{customerId}")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCustomer(@PathVariable Long customerId) {
        customerService.delete(customerId);
    }

    @PostMapping("/{customerId}/restore")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public CustomerDTO restoreCustomer(@PathVariable Long customerId) {
        return customerService.restore(customerId);
    }
}
