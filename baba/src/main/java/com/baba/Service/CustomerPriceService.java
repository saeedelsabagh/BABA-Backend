package com.baba.Service;

import com.baba.dto.CustomerPriceDTO;
import com.baba.entity.Customer;
import com.baba.entity.CustomerPrice;
import com.baba.entity.Product;
import com.baba.enums.CustomerCategory;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerPriceRepository;
import com.baba.repository.CustomerRepository;
import com.baba.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
        if (dto == null || dto.getCustomerId() == null || dto.getProductId() == null
                || dto.getPrice() == null || dto.getPrice().signum() < 0) {
            throw new BusinessRuleException(
                    "Customer, product, and a non-negative price are required"
            );
        }

        Customer customer = customerRepository.findById(dto.getCustomerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Customer not found: " + dto.getCustomerId()
                ));
        if (customer.getCategory() != CustomerCategory.BIG_WHOLESALE) {
            throw new BusinessRuleException(
                    "Fixed prices are only available for big wholesale customers"
            );
        }

        Product product = productRepository.findById(dto.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found: " + dto.getProductId()
                ));

        CustomerPrice price = new CustomerPrice();
        price.setCustomer(customer);
        price.setProduct(product);
        price.setPrice(dto.getPrice());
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
