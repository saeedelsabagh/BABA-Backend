package com.baba.Service;

import com.baba.dto.CustomerPriceDTO;
import com.baba.dto.PagedResponse;
import com.baba.entity.Customer;
import com.baba.entity.CustomerPrice;
import com.baba.entity.Product;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerPriceRepository;
import com.baba.repository.CustomerRepository;
import com.baba.repository.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@Transactional
public class CustomerPriceService {

    private final CustomerPriceRepository priceRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;

    public CustomerPriceService(
            CustomerPriceRepository priceRepository,
            CustomerRepository customerRepository,
            ProductRepository productRepository
    ) {
        this.priceRepository = priceRepository;
        this.customerRepository = customerRepository;
        this.productRepository = productRepository;
    }

    public CustomerPriceDTO create(CustomerPriceDTO dto) {
        CustomerPrice price = convertToEntity(dto);
        ensureUnique(price.getCustomer().getId(), price.getProduct().getId(), null);
        price.getCustomer().setHasFixedPrices(true);
        customerRepository.save(price.getCustomer());
        return convertToDTO(priceRepository.save(price));
    }

    @Transactional(readOnly = true)
    public List<CustomerPriceDTO> getAllCustomerPrices() {
        return priceRepository.findAll().stream()
                .map(this::convertToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public PagedResponse<CustomerPriceDTO> getCustomerPricePage(String keyword, Long customerId,
                                                                int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Page<CustomerPriceDTO> result = priceRepository.searchPage(
                keyword == null ? "" : keyword.trim(), customerId,
                PageRequest.of(safePage, safeSize)).map(this::convertToDTO);
        return PagedResponse.from(result);
    }

    public record ProductPriceRow(Long id, String name, String unit, String code,
                                  BigDecimal retailPrice, BigDecimal wholesalePrice,
                                  BigDecimal purchasePrice, BigDecimal customerPrice,
                                  Long customerPriceId) {}

    @Transactional(readOnly = true)
    public PagedResponse<ProductPriceRow> getProductRowsPage(Long customerId, String keyword,
                                                             int page, int size) {
        if (customerId != null && !customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer not found: " + customerId);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Page<ProductPriceRow> result = priceRepository.searchProductRowsPage(
                customerId, keyword == null ? "" : keyword.trim(),
                PageRequest.of(safePage, safeSize)).map(row -> new ProductPriceRow(
                        (Long) row[0], (String) row[1], (String) row[2], (String) row[3],
                        (BigDecimal) row[4], (BigDecimal) row[5], (BigDecimal) row[6],
                        (BigDecimal) row[7], (Long) row[8]));
        return PagedResponse.from(result);
    }

    @Transactional(readOnly = true)
    public List<CustomerPriceDTO> getCustomerPrices(Long customerId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer not found: " + customerId);
        }
        return priceRepository.findByCustomerId(customerId).stream()
                .map(this::convertToDTO)
                .toList();
    }

    public CustomerPriceDTO update(Long priceId, CustomerPriceDTO dto) {
        CustomerPrice existing = findPrice(priceId);
        CustomerPrice updatedValues = convertToEntity(dto);
        ensureUnique(
                updatedValues.getCustomer().getId(),
                updatedValues.getProduct().getId(),
                priceId
        );

        existing.setCustomer(updatedValues.getCustomer());
        existing.setProduct(updatedValues.getProduct());
        existing.setPrice(updatedValues.getPrice());
        updatedValues.getCustomer().setHasFixedPrices(true);
        customerRepository.save(updatedValues.getCustomer());
        return convertToDTO(priceRepository.save(existing));
    }

    public void delete(Long priceId) {
        priceRepository.delete(findPrice(priceId));
    }

    public CustomerPrice convertToEntity(CustomerPriceDTO dto) {
        if (dto == null || dto.getCustomerId() == null || dto.getProductId() == null) {
            throw new BusinessRuleException("Customer and product are required");
        }
        Customer customer = customerRepository.findById(dto.getCustomerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Customer not found: " + dto.getCustomerId()
                ));
        Product product = productRepository.findById(dto.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found: " + dto.getProductId()
                ));
        CustomerPrice price = new CustomerPrice();
        price.setCustomer(customer);
        price.setProduct(product);
        price.setPrice(dto.getPrice() == null ? java.math.BigDecimal.ZERO : dto.getPrice());
        return price;
    }

    public CustomerPriceDTO convertToDTO(CustomerPrice price) {
        if (price == null) return null;

        CustomerPriceDTO dto = new CustomerPriceDTO();
        dto.setId(price.getId());
        dto.setCustomerId(price.getCustomer().getId());
        dto.setCustomerName(price.getCustomer().getName());
        dto.setProductId(price.getProduct().getId());
        dto.setProductName(price.getProduct().getName());
        dto.setPrice(price.getPrice());
        return dto;
    }

    private CustomerPrice findPrice(Long priceId) {
        if (priceId == null) {
            throw new BusinessRuleException("Customer price ID is required");
        }
        return priceRepository.findById(priceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Customer price not found: " + priceId
                ));
    }

    private void ensureUnique(Long customerId, Long productId, Long currentId) {
        priceRepository.findByCustomerIdAndProductId(customerId, productId)
                .filter(existing -> !existing.getId().equals(currentId))
                .ifPresent(existing -> {
                    throw new DuplicateResourceException(
                            "A customer price already exists for this product"
                    );
                });
    }
}
