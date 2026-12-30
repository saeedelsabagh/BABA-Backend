package com.baba.Service;

import com.baba.dto.StockReturnWasteDTO;
import com.baba.dto.ReturnableInvoiceItemDTO;
import com.baba.entity.*;
import com.baba.enums.InvoiceType;
import com.baba.enums.CustomerCategory;
import com.baba.enums.MovementType;
import com.baba.enums.StockOperationType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.InsufficientStockException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@Transactional
public class StockReturnWasteService {
    private final StockReturnWasteRepository operationRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository stockRepository;
    private final InventoryMovementRepository movementRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final CustomerRepository customerRepository;
    private final ProductService productService;
    private final EntityManager entityManager;

    public StockReturnWasteService(StockReturnWasteRepository operationRepository,
                                   ProductRepository productRepository,
                                   WarehouseRepository warehouseRepository,
                                   WarehouseStockRepository stockRepository,
                                   InventoryMovementRepository movementRepository,
                                   InvoiceRepository invoiceRepository,
                                   InvoiceItemRepository invoiceItemRepository,
                                   CustomerRepository customerRepository,
                                   ProductService productService,
                                   EntityManager entityManager) {
        this.operationRepository = operationRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockRepository = stockRepository;
        this.movementRepository = movementRepository;
        this.invoiceRepository = invoiceRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.customerRepository = customerRepository;
        this.productService = productService;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<StockReturnWasteDTO> getAll() {
        return operationRepository.findAllByOrderByOperationDateDescIdDesc().stream().map(this::toDTO).toList();
    }

    @Transactional(readOnly = true)
    public boolean hasReturnsForInvoice(Long invoiceId) {
        return operationRepository.existsForInvoice(invoiceId);
    }

    @Transactional(readOnly = true)
    public List<ReturnableInvoiceItemDTO> getReturnableInvoiceItems(LocalDate date, Long customerId, InvoiceType invoiceType) {
        if (date == null) throw new BusinessRuleException("حدد تاريخ الفاتورة.");
        if (invoiceType != null && (invoiceType == InvoiceType.BIG_WHOLESALE || invoiceType == InvoiceType.MEDIUM_WHOLESALE) && customerId == null) {
            throw new BusinessRuleException("اكتب اسم العميل واختاره من القائمة للبحث في فواتير الجملة.");
        }
        if (customerId != null) {
            customerRepository.findById(customerId).orElseThrow(() -> new ResourceNotFoundException("العميل غير موجود."));
        }
        InvoiceType effectiveType = customerId == null && invoiceType == null ? InvoiceType.SMALL_WHOLESALE : invoiceType;
        List<Invoice> invoices = invoiceRepository.findReturnableSales(date.atStartOfDay(),
                date.plusDays(1).atStartOfDay(), customerId, effectiveType);
        if (invoices.isEmpty()) return List.of();
        Map<Long, List<InvoiceItem>> itemsByInvoice = invoiceItemRepository.findByInvoiceIdInAndActiveTrue(
                invoices.stream().map(Invoice::getId).toList()).stream()
                .filter(item -> item.getQuantity().compareTo(item.getReturnedQuantity()) > 0)
                .collect(Collectors.groupingBy(item -> item.getInvoice().getId()));
        List<Long> itemIds = itemsByInvoice.values().stream().flatMap(List::stream).map(InvoiceItem::getId).toList();
        Map<Long, Long> warehouseByItem = new HashMap<>();
        if (!itemIds.isEmpty()) {
            for (Object[] movement : movementRepository.findLatestWarehouseByInvoiceItemIds(itemIds, List.of(-1L))) {
                warehouseByItem.put((Long) movement[0], (Long) movement[1]);
            }
        }
        List<ReturnableInvoiceItemDTO> result = new ArrayList<>();
        for (Invoice invoice : invoices) {
            Long actualCustomerId = invoice.getCustomer() == null ? null : invoice.getCustomer().getId();
            for (InvoiceItem item : itemsByInvoice.getOrDefault(invoice.getId(), List.of())) {
                BigDecimal available = item.getQuantity().subtract(item.getReturnedQuantity());
                ReturnableInvoiceItemDTO row = new ReturnableInvoiceItemDTO();
                row.setInvoiceItemId(item.getId()); row.setInvoiceId(invoice.getId());
                row.setInvoiceNumber(invoice.getInvoiceNumber()); row.setInvoiceDate(date); row.setInvoiceType(invoice.getType());
                row.setCustomerId(actualCustomerId); row.setCustomerName(invoice.getCustomer() == null ? null : invoice.getCustomer().getName());
                row.setWarehouseId(warehouseByItem.get(item.getId()));
                row.setProductId(item.getProduct().getId()); row.setProductName(item.getProductName());
                row.setProductCode(item.getProduct().getCode()); row.setUnit(item.getProduct().getUnit());
                row.setSoldQuantity(item.getQuantity()); row.setReturnedQuantity(item.getReturnedQuantity());
                row.setAvailableQuantity(available); row.setUnitPrice(item.getUnitPrice());
                result.add(row);
            }
        }
        return result;
    }

    public StockReturnWasteDTO create(StockReturnWasteDTO dto) {
        validate(dto);
        StockReturnWaste operation = new StockReturnWaste();
        ReturnContext context = prepareContext(dto);
        Customer lockedCustomer = lockCustomers(context.customer() == null ? null : context.customer().getId())
                .get(dto.getCustomerId());
        applyDetails(operation, dto, context);
        operation.setOperationNumber("PENDING-" + System.nanoTime());
        operationRepository.saveAndFlush(operation);
        String prefix = operation.getType() == StockOperationType.RETURN ? "RT" : "DS";
        operation.setOperationNumber(String.format("%s-%d-%05d", prefix, operation.getOperationDate().getYear(), operation.getId()));
        applyStock(operation, lockedCustomer);
        operationRepository.save(operation);
        return toDTO(operation);
    }

    public StockReturnWasteDTO update(Long id, StockReturnWasteDTO dto) {
        validate(dto);
        StockReturnWaste operation = findForUpdate(id);
        ReturnContext context = prepareContext(dto);
        Map<Long, Customer> lockedCustomers = lockCustomers(
                operation.getCustomer() == null ? null : operation.getCustomer().getId(), dto.getCustomerId());
        Product nextProduct = context.product();
        Warehouse nextWarehouse = context.warehouse();
        boolean sameStockKey = operation.getProduct().getId().equals(nextProduct.getId())
                && operation.getWarehouse().getId().equals(nextWarehouse.getId());
        BigDecimal previousDelta = signedDelta(operation.getType(), operation.getQuantity());
        BigDecimal nextDelta = signedDelta(dto.getType(), dto.getQuantity());

        if (sameStockKey) {
            changeStock(operation.getWarehouse(), operation.getProduct(), nextDelta.subtract(previousDelta));
        } else {
            changeStock(operation.getWarehouse(), operation.getProduct(), previousDelta.negate());
            changeStock(nextWarehouse, nextProduct, nextDelta);
        }

        reverseInvoiceReturn(operation);
        reverseCustomerBalance(operation, lockedCustomers.get(
                operation.getCustomer() == null ? null : operation.getCustomer().getId()));
        applyDetails(operation, dto, context);
        applyInvoiceReturn(operation);
        applyCustomerBalance(operation, lockedCustomers.get(dto.getCustomerId()));
        InventoryMovement movement = operation.getMovement();
        if (movement == null) {
            movement = new InventoryMovement();
            operation.setMovement(movement);
        }
        applyMovement(movement, operation);
        movementRepository.save(movement);
        return toDTO(operationRepository.save(operation));
    }

    public void delete(Long id) {
        StockReturnWaste operation = findForUpdate(id);
        Customer lockedCustomer = lockCustomers(operation.getCustomer() == null ? null : operation.getCustomer().getId())
                .get(operation.getCustomer() == null ? null : operation.getCustomer().getId());
        changeStock(operation.getWarehouse(), operation.getProduct(), signedDelta(operation.getType(), operation.getQuantity()).negate());
        reverseInvoiceReturn(operation);
        reverseCustomerBalance(operation, lockedCustomer);
        if (operation.getMovement() != null) {
            InventoryMovement movement = operation.getMovement();
            operation.setMovement(null);
            operationRepository.saveAndFlush(operation);
            movementRepository.delete(movement);
        }
        operationRepository.delete(operation);
    }

    public void deleteForInvoiceItems(List<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) return;
        List<StockReturnWaste> operations = new ArrayList<>();
        for (Long operationId : operationRepository.findIdsForInvoiceItems(itemIds).stream().sorted().toList()) {
            StockReturnWaste operation = lockOperation(operationId);
            if (operation == null || operation.getInvoiceItem() == null
                    || !itemIds.contains(operation.getInvoiceItem().getId())) continue;
            operations.add(operation);
        }
        Map<Long, Customer> lockedCustomers = lockCustomers(operations.stream()
                .map(StockReturnWaste::getCustomer).filter(Objects::nonNull).map(Customer::getId).toArray(Long[]::new));
        for (StockReturnWaste operation : operations) {
            changeStock(operation.getWarehouse(), operation.getProduct(), signedDelta(operation.getType(), operation.getQuantity()).negate());
            reverseInvoiceReturn(operation);
            reverseCustomerBalance(operation, lockedCustomers.get(
                    operation.getCustomer() == null ? null : operation.getCustomer().getId()));
            if (operation.getMovement() != null) {
                InventoryMovement movement = operation.getMovement();
                operation.setMovement(null);
                operationRepository.saveAndFlush(operation);
                movementRepository.delete(movement);
            }
            operationRepository.delete(operation);
        }
        operationRepository.flush();
    }

    public void detachCustomer(Long customerId) {
        Customer customer = customerRepository.findById(customerId).orElse(null);
        if (customer == null) return;
        List<StockReturnWaste> operations = new ArrayList<>();
        for (Long operationId : operationRepository.findIdsByCustomerId(customerId)) {
            StockReturnWaste operation = lockOperation(operationId);
            if (operation == null || operation.getCustomer() == null
                    || !customerId.equals(operation.getCustomer().getId())) continue;
            operation.setCustomerDisplayName(customer.getName());
            operation.setCustomer(null);
            operation.setCustomerBalanceImpact(BigDecimal.ZERO);
            operations.add(operation);
        }
        operationRepository.saveAll(operations);
    }

    private void validate(StockReturnWasteDTO dto) {
        if (dto == null || dto.getType() == null || dto.getWarehouseId() == null)
            throw new BusinessRuleException("حدد نوع العملية والصنف والمخزن.");
        if (dto.getType() == StockOperationType.WASTE && dto.getProductId() == null)
            throw new BusinessRuleException("حدد الصنف التالف.");
        if (dto.getType() == StockOperationType.RETURN && dto.getProductId() == null)
            throw new BusinessRuleException("اختار صنف المرتجع.");
        if (dto.getQuantity() == null || dto.getQuantity().compareTo(BigDecimal.ZERO) <= 0)
            throw new BusinessRuleException("الكمية يجب أن تكون أكبر من صفر.");
        if (dto.getOperationDate() == null)
            throw new BusinessRuleException("تاريخ العملية مطلوب.");
        if (dto.getReferenceNumber() != null && dto.getReferenceNumber().length() > 120)
            throw new BusinessRuleException("رقم المرجع يجب ألا يزيد عن 120 حرفًا.");
        if (dto.getCustomerName() != null && dto.getCustomerName().length() > 160)
            throw new BusinessRuleException("اسم العميل يجب ألا يزيد عن 160 حرفًا.");
        if (dto.getNotes() != null && dto.getNotes().length() > 1000)
            throw new BusinessRuleException("الملاحظات يجب ألا تزيد عن 1000 حرف.");
    }

    private ReturnContext prepareContext(StockReturnWasteDTO dto) {
        Product product = findProduct(dto.getProductId());
        Customer customer = dto.getCustomerId() == null ? null
                : customerRepository.findById(dto.getCustomerId())
                        .orElseThrow(() -> new ResourceNotFoundException("العميل غير موجود."));
        BigDecimal soldUnitPrice = BigDecimal.ZERO;
        if (dto.getType() == StockOperationType.RETURN || customer != null) {
            CustomerCategory category = customer == null ? CustomerCategory.SMALL_WHOLESALE : customer.getCategory();
            soldUnitPrice = productService.getApplicablePrice(category, customer, product,
                    customer != null && customer.hasFixedPrices());
        }
        Warehouse warehouse = findWarehouse(dto.getWarehouseId());
        BigDecimal unitCost = getUnitCost(product);
        BigDecimal totalValue = dto.getType() == StockOperationType.RETURN
                ? soldUnitPrice.multiply(dto.getQuantity())
                : unitCost.multiply(dto.getQuantity());
        return new ReturnContext(product, warehouse, null, customer, unitCost, soldUnitPrice, totalValue);
    }

    private void applyDetails(StockReturnWaste operation, StockReturnWasteDTO dto, ReturnContext context) {
        operation.setType(dto.getType());
        operation.setProduct(context.product());
        operation.setWarehouse(context.warehouse());
        operation.setInvoiceItem(context.invoiceItem());
        operation.setCustomer(context.customer());
        operation.setCustomerDisplayName(context.customer() == null
                ? trim(dto.getCustomerName()) : context.customer().getName());
        operation.setQuantity(dto.getQuantity());
        operation.setOperationDate(dto.getOperationDate());
        operation.setUnitCost(context.unitCost());
        operation.setSoldUnitPrice(context.soldUnitPrice());
        operation.setTotalValue(context.totalValue());
        operation.setReferenceNumber(trim(dto.getReferenceNumber()));
        operation.setNotes(trim(dto.getNotes()));
    }

    private void applyInvoiceReturn(StockReturnWaste operation) {
        if (operation.getInvoiceItem() != null)
            operation.getInvoiceItem().setReturnedQuantity(operation.getInvoiceItem().getReturnedQuantity().add(operation.getQuantity()));
    }

    private void reverseInvoiceReturn(StockReturnWaste operation) {
        if (operation.getInvoiceItem() != null)
            operation.getInvoiceItem().setReturnedQuantity(operation.getInvoiceItem().getReturnedQuantity().subtract(operation.getQuantity()).max(BigDecimal.ZERO));
    }

    private void applyCustomerBalance(StockReturnWaste operation, Customer customer) {
        if (customer == null) {
            operation.setCustomerBalanceImpact(BigDecimal.ZERO);
            return;
        }
        BigDecimal before = customer.getBalance();
        BigDecimal credit = operation.getType() == StockOperationType.RETURN
                ? operation.getTotalValue()
                : operation.getSoldUnitPrice().multiply(operation.getQuantity());
        BigDecimal after = before.subtract(credit).max(BigDecimal.ZERO);
        customer.setBalance(after);
        operation.setCustomerBalanceImpact(before.subtract(after));
    }

    private void reverseCustomerBalance(StockReturnWaste operation, Customer customer) {
        if (customer != null && operation.getCustomerBalanceImpact() != null)
            customer.setBalance(customer.getBalance().add(operation.getCustomerBalanceImpact()));
    }

    private void applyStock(StockReturnWaste operation, Customer lockedCustomer) {
        changeStock(operation.getWarehouse(), operation.getProduct(), signedDelta(operation.getType(), operation.getQuantity()));
        applyInvoiceReturn(operation);
        applyCustomerBalance(operation, lockedCustomer);
        InventoryMovement movement = new InventoryMovement();
        applyMovement(movement, operation);
        movementRepository.save(movement);
        operation.setMovement(movement);
    }

    private void applyMovement(InventoryMovement movement, StockReturnWaste operation) {
        movement.setProduct(operation.getProduct());
        movement.setWarehouse(operation.getWarehouse());
        movement.setType(operation.getType() == StockOperationType.RETURN ? MovementType.IN : MovementType.OUT);
        movement.setQuantity(operation.getQuantity());
        movement.setCreatedAt(operation.getOperationDate().atStartOfDay());
        String kind = operation.getType() == StockOperationType.RETURN ? "مرتجع مخزون" : "تالف مخزون";
        movement.setNotes(kind + " " + operation.getOperationNumber()
                + (operation.getReferenceNumber() == null ? "" : " - مرجع " + operation.getReferenceNumber())
                + (operation.getNotes() == null ? "" : " - " + operation.getNotes()));
    }

    private void changeStock(Warehouse warehouse, Product product, BigDecimal delta) {
        if (delta.compareTo(BigDecimal.ZERO) == 0) return;
        warehouseRepository.findByIdForUpdate(warehouse.getId())
                .orElseThrow(() -> new ResourceNotFoundException("المخزن غير موجود."));
        WarehouseStock stock = stockRepository.findByWarehouseIdAndProductIdForUpdate(warehouse.getId(), product.getId()).orElse(null);
        if (stock == null) {
            if (delta.compareTo(BigDecimal.ZERO) < 0) throw new InsufficientStockException(product.getId(), warehouse.getId(), delta.negate(), BigDecimal.ZERO);
            stock = new WarehouseStock();
            stock.setWarehouse(warehouse);
            stock.setProduct(product);
            stock.setQuantity(BigDecimal.ZERO);
        }
        BigDecimal next = stock.getQuantity().add(delta);
        if (next.compareTo(BigDecimal.ZERO) < 0) throw new InsufficientStockException(product.getId(), warehouse.getId(), delta.negate(), stock.getQuantity());
        stock.setQuantity(next);
        stockRepository.save(stock);
    }

    private BigDecimal signedDelta(StockOperationType type, BigDecimal quantity) {
        return type == StockOperationType.RETURN ? quantity : quantity.negate();
    }

    private BigDecimal getUnitCost(Product product) {
        BigDecimal cost = product.getCostPrice();
        return cost == null || cost.compareTo(BigDecimal.ZERO) <= 0
                ? (product.getPurchasePrice() == null ? BigDecimal.ZERO : product.getPurchasePrice())
                : cost;
    }

    private Product findProduct(Long id) {
        return productRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("الصنف غير موجود."));
    }

    private Warehouse findWarehouse(Long id) {
        return warehouseRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("المخزن غير موجود."));
    }

    private StockReturnWaste findForUpdate(Long id) {
        StockReturnWaste operation = lockOperation(id);
        if (operation == null) throw new ResourceNotFoundException("عملية المرتجع أو التالف غير موجودة.");
        return operation;
    }

    private StockReturnWaste lockOperation(Long id) {
        StockReturnWaste operation = operationRepository.findByIdForUpdate(id).orElse(null);
        if (operation == null) return null;
        entityManager.refresh(operation, LockModeType.PESSIMISTIC_WRITE);
        if (operation.getInvoiceItem() != null)
            lockInvoiceItem(operation.getInvoiceItem().getId());
        return operation;
    }

    private InvoiceItem lockInvoiceItem(Long id) {
        InvoiceItem item = invoiceItemRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("سطر الفاتورة غير موجود."));
        entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
        return item;
    }

    private Map<Long, Customer> lockCustomers(Long... ids) {
        List<Long> customerIds = Arrays.stream(ids).filter(Objects::nonNull).distinct().sorted().toList();
        if (customerIds.isEmpty()) return new HashMap<>();
        Map<Long, Customer> locked = new HashMap<>();
        entityManager.flush();
        customerIds.forEach(id -> {
            Customer customer = customerRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("العميل غير موجود."));
            entityManager.refresh(customer, LockModeType.PESSIMISTIC_WRITE);
            locked.put(id, customer);
        });
        return locked;
    }

    private String trim(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    private StockReturnWasteDTO toDTO(StockReturnWaste operation) {
        StockReturnWasteDTO dto = new StockReturnWasteDTO();
        dto.setId(operation.getId()); dto.setOperationNumber(operation.getOperationNumber()); dto.setType(operation.getType());
        dto.setProductId(operation.getProduct().getId()); dto.setProductName(operation.getProduct().getName());
        dto.setProductCode(operation.getProduct().getCode()); dto.setUnit(operation.getProduct().getUnit());
        dto.setWarehouseId(operation.getWarehouse().getId()); dto.setWarehouseName(operation.getWarehouse().getName());
        dto.setQuantity(operation.getQuantity()); dto.setOperationDate(operation.getOperationDate());
        dto.setUnitCost(operation.getUnitCost()); dto.setTotalValue(operation.getTotalValue());
        dto.setSoldUnitPrice(operation.getSoldUnitPrice()); dto.setCustomerBalanceImpact(operation.getCustomerBalanceImpact());
        if (operation.getInvoiceItem() != null) {
            InvoiceItem item = operation.getInvoiceItem();
            Invoice invoice = item.getInvoice();
            dto.setInvoiceItemId(item.getId()); dto.setInvoiceId(invoice.getId());
            dto.setInvoiceNumber(invoice.getInvoiceNumber()); dto.setInvoiceType(invoice.getType().name());
            dto.setInvoiceDate(invoice.getCreatedAt().toLocalDate());
            dto.setInvoiceItemQuantity(item.getQuantity()); dto.setReturnedQuantity(item.getReturnedQuantity());
            dto.setCustomerId(operation.getCustomer() == null ? null : operation.getCustomer().getId());
            dto.setCustomerName(operation.getCustomer() == null ? operation.getCustomerDisplayName() : operation.getCustomer().getName());
        }
        if (operation.getType() == StockOperationType.RETURN || operation.getType() == StockOperationType.WASTE) {
            dto.setInvoiceType(operation.getCustomer() == null ? InvoiceType.SMALL_WHOLESALE.name() : operation.getCustomer().getCategory().name());
            dto.setInvoiceDate(operation.getOperationDate());
        }
        dto.setCustomerId(operation.getCustomer() == null ? null : operation.getCustomer().getId());
        dto.setCustomerName(operation.getCustomer() == null ? operation.getCustomerDisplayName() : operation.getCustomer().getName());
        dto.setReferenceNumber(operation.getReferenceNumber()); dto.setNotes(operation.getNotes());
        return dto;
    }

    private record ReturnContext(Product product, Warehouse warehouse, InvoiceItem invoiceItem,
                                 Customer customer, BigDecimal unitCost, BigDecimal soldUnitPrice,
                                 BigDecimal totalValue) {}
}
