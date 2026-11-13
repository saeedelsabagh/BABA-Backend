package com.baba.Service;

import com.baba.dto.StockReturnWasteDTO;
import com.baba.dto.ReturnableInvoiceItemDTO;
import com.baba.entity.*;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.CustomerCategory;
import com.baba.enums.MovementType;
import com.baba.enums.StockOperationType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.InsufficientStockException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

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

    public StockReturnWasteService(StockReturnWasteRepository operationRepository,
                                   ProductRepository productRepository,
                                   WarehouseRepository warehouseRepository,
                                   WarehouseStockRepository stockRepository,
                                   InventoryMovementRepository movementRepository,
                                   InvoiceRepository invoiceRepository,
                                   InvoiceItemRepository invoiceItemRepository,
                                   CustomerRepository customerRepository,
                                   ProductService productService) {
        this.operationRepository = operationRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockRepository = stockRepository;
        this.movementRepository = movementRepository;
        this.invoiceRepository = invoiceRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.customerRepository = customerRepository;
        this.productService = productService;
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
        List<ReturnableInvoiceItemDTO> result = new ArrayList<>();
        for (Invoice invoice : invoiceRepository.findAllByOrderByCreatedAtDesc()) {
            if (invoice.getDirection() != InvoiceDirection.SALE || invoice.getStatus() != InvoiceStatus.CONFIRMED
                    || (invoiceType != null && invoice.getType() != invoiceType) || invoice.getCreatedAt() == null
                    || !invoice.getCreatedAt().toLocalDate().equals(date)) continue;
            Long actualCustomerId = invoice.getCustomer() == null ? null : invoice.getCustomer().getId();
            if (customerId != null && !customerId.equals(actualCustomerId)) continue;
            if (customerId == null && invoiceType == null && invoice.getType() != InvoiceType.SMALL_WHOLESALE) continue;
            for (InvoiceItem item : invoiceItemRepository.findByInvoiceIdAndActiveTrue(invoice.getId())) {
                int available = item.getQuantity() - item.getReturnedQuantity();
                if (available <= 0) continue;
                ReturnableInvoiceItemDTO row = new ReturnableInvoiceItemDTO();
                row.setInvoiceItemId(item.getId()); row.setInvoiceId(invoice.getId());
                row.setInvoiceNumber(invoice.getInvoiceNumber()); row.setInvoiceDate(date); row.setInvoiceType(invoice.getType());
                row.setCustomerId(actualCustomerId); row.setCustomerName(invoice.getCustomer() == null ? null : invoice.getCustomer().getName());
                movementRepository.findByInvoiceItemIdOrderByCreatedAtDescIdDesc(item.getId()).stream()
                        .filter(movement -> movement.getType() == MovementType.OUT)
                        .findFirst().ifPresent(movement -> row.setWarehouseId(movement.getWarehouse().getId()));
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
        ReturnContext context = prepareContext(dto, null);
        applyDetails(operation, dto, context);
        operation.setOperationNumber("PENDING-" + System.nanoTime());
        operationRepository.saveAndFlush(operation);
        String prefix = operation.getType() == StockOperationType.RETURN ? "RT" : "DS";
        operation.setOperationNumber(String.format("%s-%d-%05d", prefix, operation.getOperationDate().getYear(), operation.getId()));
        applyStock(operation);
        operationRepository.save(operation);
        return toDTO(operation);
    }

    public StockReturnWasteDTO update(Long id, StockReturnWasteDTO dto) {
        validate(dto);
        StockReturnWaste operation = find(id);
        ReturnContext context = prepareContext(dto, operation);
        Product nextProduct = context.product();
        Warehouse nextWarehouse = context.warehouse();
        boolean sameStockKey = operation.getProduct().getId().equals(nextProduct.getId())
                && operation.getWarehouse().getId().equals(nextWarehouse.getId());
        int previousDelta = signedDelta(operation.getType(), operation.getQuantity());
        int nextDelta = signedDelta(dto.getType(), dto.getQuantity());

        if (sameStockKey) {
            changeStock(operation.getWarehouse(), operation.getProduct(), nextDelta - previousDelta);
        } else {
            changeStock(operation.getWarehouse(), operation.getProduct(), -previousDelta);
            changeStock(nextWarehouse, nextProduct, nextDelta);
        }

        reverseInvoiceReturn(operation);
        reverseCustomerBalance(operation);
        applyDetails(operation, dto, context);
        applyInvoiceReturn(operation);
        applyCustomerBalance(operation);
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
        StockReturnWaste operation = find(id);
        changeStock(operation.getWarehouse(), operation.getProduct(), -signedDelta(operation.getType(), operation.getQuantity()));
        reverseInvoiceReturn(operation);
        reverseCustomerBalance(operation);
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
        for (StockReturnWaste operation : operationRepository.findForInvoiceItems(itemIds)) {
            changeStock(operation.getWarehouse(), operation.getProduct(), -signedDelta(operation.getType(), operation.getQuantity()));
            reverseInvoiceReturn(operation);
            reverseCustomerBalance(operation);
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
        List<StockReturnWaste> operations = operationRepository.findByCustomerId(customerId);
        for (StockReturnWaste operation : operations) {
            operation.setCustomerDisplayName(customer.getName());
            operation.setCustomer(null);
            operation.setCustomerBalanceImpact(BigDecimal.ZERO);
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
        if (dto.getQuantity() == null || dto.getQuantity() < 1)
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

    private ReturnContext prepareContext(StockReturnWasteDTO dto, StockReturnWaste current) {
        Product product = findProduct(dto.getProductId());
        InvoiceItem invoiceItem = null;
        Customer customer = null;
        BigDecimal soldUnitPrice = BigDecimal.ZERO;
        BigDecimal returnValue = BigDecimal.ZERO;
        if (dto.getType() == StockOperationType.RETURN) {
            if (dto.getInvoiceItemId() == null && current == null)
                throw new BusinessRuleException("اختر صنفًا من فاتورة بيع أصلية للمرتجع.");
            if (dto.getInvoiceItemId() != null) {
                invoiceItem = invoiceItemRepository.findById(dto.getInvoiceItemId())
                        .orElseThrow(() -> new ResourceNotFoundException("سطر الفاتورة غير موجود."));
                Invoice sale = invoiceItem.getInvoice();
                if (!invoiceItem.isActive() || sale.getDirection() != InvoiceDirection.SALE
                        || sale.getStatus() != InvoiceStatus.CONFIRMED
                        || !invoiceItem.getProduct().getId().equals(product.getId()))
                    throw new BusinessRuleException("صنف المرتجع لا يطابق فاتورة بيع صالحة.");
                Long saleCustomerId = sale.getCustomer() == null ? null : sale.getCustomer().getId();
                if (!java.util.Objects.equals(saleCustomerId, dto.getCustomerId()))
                    throw new BusinessRuleException("عميل المرتجع لا يطابق عميل الفاتورة.");
                boolean correctWarehouse = movementRepository.findByInvoiceItemIdOrderByCreatedAtDescIdDesc(invoiceItem.getId())
                        .stream().anyMatch(m -> m.getType() == MovementType.OUT && m.getWarehouse().getId().equals(dto.getWarehouseId()));
                if (!correctWarehouse) throw new BusinessRuleException("مخزن المرتجع لا يطابق مخزن الفاتورة.");
                int alreadyReturned = invoiceItem.getReturnedQuantity()
                        - (current != null && current.getInvoiceItem() != null
                        && current.getInvoiceItem().getId().equals(invoiceItem.getId()) ? current.getQuantity() : 0);
                if (alreadyReturned + dto.getQuantity() > invoiceItem.getQuantity())
                    throw new BusinessRuleException("كمية المرتجع أكبر من الكمية المتبقية في الفاتورة.");
                customer = sale.getCustomer();
                BigDecimal lineNet = invoiceItem.getLineTotal();
                if (sale.getSubtotal().signum() > 0)
                    lineNet = lineNet.multiply(sale.getTotal()).divide(sale.getSubtotal(), 2, java.math.RoundingMode.HALF_UP);
                BigDecimal priorCredit = lineNet.multiply(BigDecimal.valueOf(alreadyReturned))
                        .divide(BigDecimal.valueOf(invoiceItem.getQuantity()), 2, java.math.RoundingMode.HALF_UP);
                BigDecimal nextCredit = lineNet.multiply(BigDecimal.valueOf(alreadyReturned + dto.getQuantity()))
                        .divide(BigDecimal.valueOf(invoiceItem.getQuantity()), 2, java.math.RoundingMode.HALF_UP);
                returnValue = nextCredit.subtract(priorCredit);
                soldUnitPrice = returnValue.divide(BigDecimal.valueOf(dto.getQuantity()), 2, java.math.RoundingMode.HALF_UP);
            } else {
                if (dto.getCustomerId() != null)
                    customer = customerRepository.findById(dto.getCustomerId()).orElseThrow(() -> new ResourceNotFoundException("العميل غير موجود."));
                if (!hasBoughtProduct(customer, product))
                    throw new BusinessRuleException("لا توجد فاتورة بيع مسجلة لهذا الصنف والعميل.");
                CustomerCategory category = customer == null ? CustomerCategory.SMALL_WHOLESALE : customer.getCategory();
                soldUnitPrice = productService.getApplicablePrice(category, customer, product,
                        customer != null && customer.hasFixedPrices());
                returnValue = soldUnitPrice.multiply(BigDecimal.valueOf(dto.getQuantity()));
            }
        } else if (dto.getCustomerId() != null) {
            customer = customerRepository.findById(dto.getCustomerId()).orElseThrow(() -> new ResourceNotFoundException("العميل غير موجود."));
            if (!hasBoughtProduct(customer, product))
                throw new BusinessRuleException("العميل المحدد لم يشترِ هذا الصنف في أي فاتورة بيع؛ لا يمكن تسجيله كتالف على حسابه.");
            soldUnitPrice = productService.getApplicablePrice(customer.getCategory(), customer, product,
                    customer.hasFixedPrices());
        }
        Warehouse warehouse = findWarehouse(dto.getWarehouseId());
        BigDecimal unitCost = getUnitCost(product);
        BigDecimal totalValue = dto.getType() == StockOperationType.RETURN
                ? returnValue : unitCost.multiply(BigDecimal.valueOf(dto.getQuantity()));
        return new ReturnContext(product, warehouse, invoiceItem, customer, unitCost, soldUnitPrice, totalValue);
    }

    private boolean hasBoughtProduct(Customer customer, Product product) {
        List<Invoice> invoices = customer == null
                ? invoiceRepository.findAllByOrderByCreatedAtDesc()
                : invoiceRepository.findByCustomerIdOrderByCreatedAtDesc(customer.getId());
        for (Invoice invoice : invoices) {
            if (invoice.getDirection() != InvoiceDirection.SALE || invoice.getStatus() != InvoiceStatus.CONFIRMED)
                continue;
            if (customer == null && invoice.getType() != InvoiceType.SMALL_WHOLESALE) continue;
            for (InvoiceItem item : invoiceItemRepository.findByInvoiceIdAndActiveTrue(invoice.getId()))
                if (item.getProduct().getId().equals(product.getId()) && item.getQuantity() > 0) return true;
        }
        return false;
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
            operation.getInvoiceItem().setReturnedQuantity(operation.getInvoiceItem().getReturnedQuantity() + operation.getQuantity());
    }

    private void reverseInvoiceReturn(StockReturnWaste operation) {
        if (operation.getInvoiceItem() != null)
            operation.getInvoiceItem().setReturnedQuantity(Math.max(0, operation.getInvoiceItem().getReturnedQuantity() - operation.getQuantity()));
    }

    private void applyCustomerBalance(StockReturnWaste operation) {
        Customer customer = operation.getCustomer();
        if (customer == null) {
            operation.setCustomerBalanceImpact(BigDecimal.ZERO);
            return;
        }
        BigDecimal before = customer.getBalance();
        BigDecimal credit = operation.getType() == StockOperationType.RETURN
                ? operation.getTotalValue()
                : operation.getSoldUnitPrice().multiply(BigDecimal.valueOf(operation.getQuantity()));
        BigDecimal after = before.subtract(credit).max(BigDecimal.ZERO);
        customer.setBalance(after);
        operation.setCustomerBalanceImpact(before.subtract(after));
    }

    private void reverseCustomerBalance(StockReturnWaste operation) {
        if (operation.getCustomer() != null && operation.getCustomerBalanceImpact() != null)
            operation.getCustomer().setBalance(operation.getCustomer().getBalance().add(operation.getCustomerBalanceImpact()));
    }

    private void applyStock(StockReturnWaste operation) {
        changeStock(operation.getWarehouse(), operation.getProduct(), signedDelta(operation.getType(), operation.getQuantity()));
        applyInvoiceReturn(operation);
        applyCustomerBalance(operation);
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

    private void changeStock(Warehouse warehouse, Product product, int delta) {
        if (delta == 0) return;
        WarehouseStock stock = stockRepository.findByWarehouseIdAndProductIdForUpdate(warehouse.getId(), product.getId()).orElse(null);
        if (stock == null) {
            if (delta < 0) throw new InsufficientStockException(product.getId(), warehouse.getId(), -delta, 0);
            stock = new WarehouseStock();
            stock.setWarehouse(warehouse);
            stock.setProduct(product);
            stock.setQuantity(0);
        }
        int next = stock.getQuantity() + delta;
        if (next < 0) throw new InsufficientStockException(product.getId(), warehouse.getId(), -delta, stock.getQuantity());
        stock.setQuantity(next);
        stockRepository.save(stock);
    }

    private int signedDelta(StockOperationType type, int quantity) {
        return type == StockOperationType.RETURN ? quantity : -quantity;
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

    private StockReturnWaste find(Long id) {
        return operationRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("عملية المرتجع أو التالف غير موجودة."));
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
