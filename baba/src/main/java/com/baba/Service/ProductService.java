package com.baba.Service;

import com.baba.dto.ProductDTO;
import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.Customer;
import com.baba.entity.CustomerPrice;
import com.baba.entity.Product;
import com.baba.entity.ProductPrice;
import com.baba.entity.WarehouseStock;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceType;
import com.baba.enums.PriceCategory;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerPriceRepository;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.ProductPriceRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class ProductService {

    private final WarehouseStockRepository warehouseStockRepository;
    private final ProductRepository productRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final InventoryMovementRepository movementRepository;
    private final CustomerRepository customerRepository;
    private final WarehouseRepository warehouseRepository;
    private final CustomerPriceRepository customerPriceRepository;
    private final ProductPriceRepository productPriceRepository;

    public ProductService(
            WarehouseStockRepository warehouseStockRepository,
            ProductRepository productRepository,
            InvoiceItemRepository invoiceItemRepository,
            InventoryMovementRepository movementRepository,
            CustomerRepository customerRepository,
            WarehouseRepository warehouseRepository,
            CustomerPriceRepository customerPriceRepository,
            ProductPriceRepository productPriceRepository
    ) {
        this.warehouseStockRepository = warehouseStockRepository;
        this.productRepository = productRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.movementRepository = movementRepository;
        this.customerRepository = customerRepository;
        this.warehouseRepository = warehouseRepository;
        this.customerPriceRepository = customerPriceRepository;
        this.productPriceRepository = productPriceRepository;
    }

    @Transactional
    public ProductDTO create(ProductDTO dto) {
        Product product = convertToEntity(dto);
        rejectDuplicateName(product.getName(), null);
        return convertToDTO(productRepository.save(product));
    }

    public List<ProductDTO> getAllProducts() {
        return productRepository.findAllByOrderByNameAsc()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    public ProductDTO getProduct(Long productId) {
        return convertToDTO(findProduct(productId));
    }

    @Transactional
    public ProductDTO update(Long productId, ProductDTO dto) {
        Product product = findProduct(productId);
        Product updatedValues = convertToEntity(dto);
        rejectDuplicateName(updatedValues.getName(), productId);
        product.setName(updatedValues.getName());
        product.setCode(updatedValues.getCode());
        product.setDescription(updatedValues.getDescription());
        product.setUnit(updatedValues.getUnit());
        product.setCostPrice(updatedValues.getCostPrice());
        product.setPurchasePrice(updatedValues.getPurchasePrice());
        product.setWholesalePrice(updatedValues.getWholesalePrice());
        return convertToDTO(productRepository.save(product));
    }

    @Transactional
    public void delete(Long productId) {
        Product product = findProduct(productId);
        if (warehouseStockRepository.existsByProductId(productId)
                || invoiceItemRepository.existsByProductId(productId)
                || movementRepository.existsByProductId(productId)
                || productPriceRepository.existsByProductId(productId)
                || customerPriceRepository.existsByProductId(productId)) {
            throw new BusinessRuleException(
                    "Product cannot be deleted while it has stock, prices, invoice, or inventory history"
            );
        }
        productRepository.delete(product);
    }

    public List<WarehouseStockDTO> searchProductsGlobally(
            String keyword,
            Long customerId
    ) {
        Customer customer = getVisibleCustomer(customerId);
        String normalizedKeyword = normalizeKeyword(keyword);

        return warehouseStockRepository
                .searchAvailableAcrossWarehouses(normalizedKeyword)
                .stream()
                .map(stock -> convertStockToDTO(
                        stock,
                        getApplicablePrice(customer, stock.getProduct())
                ))
                .toList();
    }

    public List<WarehouseStockDTO> searchProductsGloballyForInvoice(
            String keyword,
            InvoiceType invoiceType,
            Long customerId
    ) {
        Customer customer = getCustomerForInvoicePricing(invoiceType, customerId);
        CustomerCategory category = CustomerCategory.valueOf(invoiceType.name());
        boolean useCustomerPrices = category == CustomerCategory.BIG_WHOLESALE
                && customer.hasFixedPrices();
        String normalizedKeyword = normalizeKeyword(keyword);
        return warehouseStockRepository
                .searchAvailableAcrossWarehouses(normalizedKeyword)
                .stream()
                .map(stock -> convertStockToDTO(
                        stock,
                        getApplicablePrice(category, customer, stock.getProduct(), useCustomerPrices)
                ))
                .toList();
    }

    public List<WarehouseStockDTO> searchProductsInWarehouse(
            Long warehouseId,
            String keyword,
            Long customerId
    ) {
        if (warehouseId == null) {
            throw new BusinessRuleException("Warehouse ID is required");
        }

        if (!warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException(
                    "Warehouse not found: " + warehouseId
            );
        }

        Customer customer = getVisibleCustomer(customerId);
        String normalizedKeyword = normalizeKeyword(keyword);

        return warehouseStockRepository
                .searchAvailableInWarehouse(warehouseId, normalizedKeyword)
                .stream()
                .map(stock -> convertStockToDTO(
                        stock,
                        getApplicablePrice(customer, stock.getProduct())
                ))
                .toList();
    }

    public List<WarehouseStockDTO> searchProductsInWarehouseForInvoice(
            Long warehouseId,
            String keyword,
            InvoiceType invoiceType,
            Long customerId
    ) {
        if (warehouseId == null) {
            throw new BusinessRuleException("Warehouse ID is required");
        }
        if (!warehouseRepository.existsById(warehouseId)) {
            throw new ResourceNotFoundException(
                    "Warehouse not found: " + warehouseId
            );
        }

        Customer customer = getCustomerForInvoicePricing(invoiceType, customerId);
        CustomerCategory category = CustomerCategory.valueOf(invoiceType.name());
        boolean useCustomerPrices = category == CustomerCategory.BIG_WHOLESALE
                && customer.hasFixedPrices();
        String normalizedKeyword = normalizeKeyword(keyword);
        return warehouseStockRepository
                .searchAvailableInWarehouse(warehouseId, normalizedKeyword)
                .stream()
                .map(stock -> convertStockToDTO(
                        stock,
                        getApplicablePrice(category, customer, stock.getProduct(), useCustomerPrices)
                ))
                .toList();
    }

    public BigDecimal getApplicablePrice(Customer customer, Product product) {
        if (customer == null) {
            throw new BusinessRuleException(
                    "Customer is required for customer-specific pricing"
            );
        }

        return getApplicablePrice(customer.getCategory(), customer, product);
    }

    public BigDecimal getApplicablePrice(
            CustomerCategory category,
            Customer customer,
            Product product
    ) {
        return getApplicablePrice(
                category,
                customer,
                product,
                category == CustomerCategory.BIG_WHOLESALE
                        && customer != null
                        && customer.hasFixedPrices()
        );
    }

    public BigDecimal getApplicablePrice(
            CustomerCategory category,
            Customer customer,
            Product product,
            boolean useCustomerPrices
    ) {
        if (category == null) {
            throw new BusinessRuleException(
                    "Customer category is required to determine price"
            );
        }

        if (product == null || product.getId() == null) {
            throw new BusinessRuleException(
                    "A saved product is required to determine price"
            );
        }

        BigDecimal price = switch (category) {
            case BIG_WHOLESALE -> {
                if (customer == null || customer.getId() == null
                        || customer.getCategory() != CustomerCategory.BIG_WHOLESALE) {
                    throw new BusinessRuleException(
                            "A big customer is required for individual pricing"
                    );
                }

                if (useCustomerPrices) {
                    var individualPrice = customerPriceRepository
                            .findByCustomerIdAndProductId(customer.getId(), product.getId())
                            .map(CustomerPrice::getPrice);
                    if (individualPrice.isPresent()) {
                        yield individualPrice.get();
                    }
                }
                yield productPriceRepository
                        .findByProductIdAndCategory(product.getId(), PriceCategory.MEDIUM_WHOLESALE)
                        .map(ProductPrice::getPrice)
                        .orElse(product.getWholesalePrice());
            }

            case MEDIUM_WHOLESALE -> productPriceRepository
                    .findByProductIdAndCategory(
                            product.getId(),
                            PriceCategory.MEDIUM_WHOLESALE
                    )
                    .map(ProductPrice::getPrice)
                    .orElseThrow(() -> new BusinessRuleException(
                            "No medium wholesale price configured for this product"
                    ));

            case SMALL_WHOLESALE -> productPriceRepository
                    .findByProductIdAndCategory(
                            product.getId(),
                            PriceCategory.SMALL_WHOLESALE
                    )
                    .map(ProductPrice::getPrice)
                    .orElseThrow(() -> new BusinessRuleException(
                            "No small wholesale price configured for this product"
                    ));
        };

        if (price == null || price.signum() < 0) {
            throw new BusinessRuleException(
                    "The configured product price is invalid"
            );
        }

        return price;
    }

    public BigDecimal getPurchasePriceForCustomer(Customer customer, Product product) {
        BigDecimal price = customerPriceRepository.findByCustomerIdAndProductId(customer.getId(), product.getId())
                .map(CustomerPrice::getPrice)
                .orElse(product.getPurchasePrice());
        if (price == null || price.signum() < 0) {
            throw new BusinessRuleException(
                    "No purchase price configured for this product"
            );
        }
        return price;
    }

    public Product convertToEntity(ProductDTO dto) {
        if (dto == null || dto.getName() == null || dto.getName().isBlank()) {
            throw new BusinessRuleException(
                    "Product name is required"
            );
        }
        if ((dto.getPurchasePrice() != null && dto.getPurchasePrice().signum() < 0)
                || (dto.getWholesalePrice() != null && dto.getWholesalePrice().signum() < 0)) {
            throw new BusinessRuleException("Product prices cannot be negative");
        }

        Product product = new Product();
        product.setName(dto.getName().strip().replaceAll("(?U)\\s+", " "));
        product.setCode(dto.getCode() == null ? null : dto.getCode().trim());
        product.setDescription(dto.getDescription());
        product.setUnit(dto.getUnit() == null || dto.getUnit().isBlank()
                ? "قطعة"
                : dto.getUnit().trim());
        product.setCostPrice(dto.getPurchasePrice() == null ? BigDecimal.ZERO : dto.getPurchasePrice());
        product.setPurchasePrice(dto.getPurchasePrice());
        product.setWholesalePrice(dto.getWholesalePrice());
        return product;
    }

    public ProductDTO convertToDTO(Product product) {
        if (product == null) {
            return null;
        }

        ProductDTO dto = new ProductDTO();
        dto.setId(product.getId());
        dto.setName(product.getName());
        dto.setCode(product.getCode());
        dto.setDescription(product.getDescription());
        dto.setUnit(product.getUnit());
        dto.setPurchasePrice(product.getPurchasePrice());
        dto.setWholesalePrice(product.getWholesalePrice());
        return dto;
    }

    private Customer getVisibleCustomer(Long customerId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Customer not found: " + customerId
                ));

        if (!customer.isVisible()) {
            throw new BusinessRuleException(
                    "Hidden customer cannot be used for product pricing"
            );
        }

        return customer;
    }

    private Customer getCustomerForInvoicePricing(
            InvoiceType invoiceType,
            Long customerId
    ) {
        if (invoiceType == null) {
            throw new BusinessRuleException("Invoice type is required for product pricing");
        }

        CustomerCategory category = CustomerCategory.valueOf(invoiceType.name());
        if (category == CustomerCategory.SMALL_WHOLESALE) {
            if (customerId != null) {
                throw new BusinessRuleException(
                        "Retail invoices do not use a customer record"
                );
            }
            return null;
        }

        Customer customer = getVisibleCustomer(customerId);
        if (customer.getCategory() != category) {
            throw new BusinessRuleException(
                    "Invoice type does not match the customer's category"
            );
        }
        return customer;
    }

    private WarehouseStockDTO convertStockToDTO(
            WarehouseStock stock,
            BigDecimal unitPrice
    ) {
        WarehouseStockDTO dto = new WarehouseStockDTO();
        dto.setId(stock.getId());
        dto.setWarehouseId(stock.getWarehouse().getId());
        dto.setWarehouseName(stock.getWarehouse().getName());
        dto.setProductId(stock.getProduct().getId());
        dto.setProductName(stock.getProduct().getName());
        dto.setProductCode(stock.getProduct().getCode());
        dto.setQuantity(stock.getQuantity());
        dto.setVersion(stock.getVersion());
        dto.setUnitPrice(unitPrice);
        return dto;
    }

    private String normalizeKeyword(String keyword) {
        return keyword == null ? "" : keyword.trim();
    }

    private Product findProduct(Long productId) {
        if (productId == null) {
            throw new BusinessRuleException("Product ID is required");
        }
        return productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found: " + productId
                ));
    }

    private void rejectDuplicateName(String name, Long currentId) {
        // Duplicate only on a 100% name match: trim and collapse repeated
        // spaces, but keep every letter and digit (and where spaces fall),
        // so names differing in any number are different products.
        String normalizedName = normalizeProductName(name);
        if (productRepository.findAll().stream()
                .anyMatch(product -> normalizeProductName(product.getName()).equals(normalizedName)
                        && !product.getId().equals(currentId))) {
            throw new DuplicateResourceException("Another product already uses this name");
        }
    }

    private String normalizeProductName(String name) {
        return name == null ? "" : name.strip().replaceAll("(?U)\\s+", " ");
    }
}
