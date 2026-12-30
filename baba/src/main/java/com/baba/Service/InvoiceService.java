package com.baba.Service;

import com.baba.dto.InvoiceDTO;
import com.baba.dto.PagedResponse;
import com.baba.dto.InvoiceItemDTO;
import com.baba.dto.RetailInvoiceRequestDTO;
import com.baba.entity.Customer;
import com.baba.entity.InventoryMovement;
import com.baba.entity.Invoice;
import com.baba.entity.InvoiceItem;
import com.baba.entity.Product;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.MovementType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.InsufficientStockException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ReceiptRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final CustomerRepository customerRepository;
    private final WarehouseStockRepository warehouseStockRepository;
    private final InventoryMovementRepository movementRepository;
    private final InvoiceItemService invoiceItemService;
    private final ProductService productService;
    private final TransactionService transactionService;
    private final ReceiptRepository receiptRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockReturnWasteService stockReturnWasteService;
    private final com.baba.repository.StockReturnWasteRepository stockReturnWasteRepository;

    public InvoiceService(
            InvoiceRepository invoiceRepository,
            InvoiceItemRepository invoiceItemRepository,
            CustomerRepository customerRepository,
            WarehouseStockRepository warehouseStockRepository,
            InventoryMovementRepository movementRepository,
            InvoiceItemService invoiceItemService,
            ProductService productService,
            TransactionService transactionService,
            ReceiptRepository receiptRepository,
            ProductRepository productRepository,
            WarehouseRepository warehouseRepository,
            StockReturnWasteService stockReturnWasteService,
            com.baba.repository.StockReturnWasteRepository stockReturnWasteRepository
    ) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.customerRepository = customerRepository;
        this.warehouseStockRepository = warehouseStockRepository;
        this.movementRepository = movementRepository;
        this.invoiceItemService = invoiceItemService;
        this.productService = productService;
        this.transactionService = transactionService;
        this.receiptRepository = receiptRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockReturnWasteService = stockReturnWasteService;
        this.stockReturnWasteRepository = stockReturnWasteRepository;
    }

    @Transactional(readOnly = true)
    public List<InvoiceDTO> getAllInvoices() {
        return convertInvoiceList(invoiceRepository.findAllByOrderByCreatedAtDesc());
    }

    @Transactional(readOnly = true)
    public PagedResponse<InvoiceDTO> getInvoicePage(String keyword, InvoiceStatus status,
                                                     InvoiceType type, InvoiceDirection direction,
                                                     boolean excludeRetailSales,
                                                     boolean excludeCancelled,
                                                     Long customerId, LocalDate fromDate,
                                                     LocalDate toDate, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        LocalDateTime from = fromDate == null ? null : fromDate.atStartOfDay();
        LocalDateTime toExclusive = toDate == null ? null : toDate.plusDays(1).atStartOfDay();
        Page<Invoice> invoicePage = invoiceRepository.searchPage(
                keyword == null ? "" : keyword.trim(), status, type, direction, excludeRetailSales, excludeCancelled, customerId,
                from, toExclusive,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")))
        );
        List<Long> invoiceIds = invoicePage.getContent().stream().map(Invoice::getId).toList();
        Map<Long, List<InvoiceItemDTO>> itemsByInvoice = new java.util.LinkedHashMap<>();
        if (!invoiceIds.isEmpty()) {
            List<Object[]> rows = invoiceRepository.findPageInvoicesWithActiveItems(invoiceIds);
            Map<Long, Long> warehouseIds = invoiceItemService.warehouseIds(rows.stream()
                    .map(row -> (InvoiceItem) row[1]).filter(java.util.Objects::nonNull).toList());
            Map<Long, java.util.Set<Long>> seenItemsByInvoice = new java.util.HashMap<>();
            for (Object[] row : rows) {
                Invoice invoice = (Invoice) row[0];
                InvoiceItem item = (InvoiceItem) row[1];
                if (item == null) continue;
                java.util.Set<Long> seenItemIds = seenItemsByInvoice.computeIfAbsent(invoice.getId(), ignored -> new java.util.HashSet<>());
                if (!seenItemIds.add(item.getId())) continue;
                itemsByInvoice.computeIfAbsent(invoice.getId(), ignored -> new ArrayList<>())
                        .add(invoiceItemService.convertToDTO(item, warehouseIds.get(item.getId())));
            }
        }
        Map<Long, BigDecimal> paidByInvoice = invoiceIds.isEmpty() ? Map.of()
                : transactionService.getInvoicePaymentSummary(invoiceIds);
        Page<InvoiceDTO> result = new PageImpl<>(invoicePage.getContent().stream()
                .map(invoice -> {
                    InvoiceDTO dto = convertToDTOWithItemDTOs(invoice, itemsByInvoice.getOrDefault(invoice.getId(), List.of()));
                    dto.setPaid(paidByInvoice.getOrDefault(invoice.getId(), BigDecimal.ZERO));
                    return dto;
                })
                .toList(), invoicePage.getPageable(), invoicePage.getTotalElements());
        return PagedResponse.from(result);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCustomerInvoiceSummary(Long customerId) {
        if (customerId == null || !customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer not found: " + customerId);
        }
        List<Object[]> summaryRows = invoiceRepository.summarizeCustomerSales(customerId);
        Object[] summary = summaryRows.isEmpty() ? null : summaryRows.get(0);
        long count = summary == null || summary[0] == null ? 0 : ((Number) summary[0]).longValue();
        BigDecimal total = summary == null || summary[1] == null ? BigDecimal.ZERO : (BigDecimal) summary[1];
        BigDecimal paid = transactionService.getInvoicePaymentSummary(customerId);
        return Map.of("invoiceCount", count, "invoiceTotal", total, "returnTotal", zero(stockReturnWasteRepository.sumReturnsForCustomer(customerId)), "returnCount", stockReturnWasteRepository.countByCustomerIdAndType(customerId, com.baba.enums.StockOperationType.RETURN), "paidTotal", paid);
    }

    private BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    @Transactional(readOnly = true)
    public InvoiceDTO getInvoice(Long invoiceId) {
        if (invoiceId == null) {
            throw new BusinessRuleException("Invoice ID is required");
        }
        Invoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Invoice not found: " + invoiceId
                ));
        return convertToDTO(invoice);
    }

    @Transactional(readOnly = true)
    public List<InvoiceDTO> getCustomerInvoices(Long customerId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer not found: " + customerId);
        }

        return convertInvoiceList(invoiceRepository.findByCustomerIdOrderByCreatedAtDesc(customerId)
                .stream()
                .filter(invoice -> invoice.getDirection() == InvoiceDirection.SALE)
                .toList());
    }

    @Transactional
    public InvoiceDTO create(InvoiceDTO request) {
        if (request == null || request.getItems() == null
                || request.getItems().isEmpty()) {
            throw new BusinessRuleException(
                    "Invoice must contain at least one item"
            );
        }

        if (request.getInvoiceNumber() == null
                || request.getInvoiceNumber().isBlank()) {
            throw new BusinessRuleException("Invoice number is required");
        }

        if (invoiceRepository.existsByInvoiceNumber(request.getInvoiceNumber())) {
            throw new DuplicateResourceException(
                    "Invoice number already exists: "
                            + request.getInvoiceNumber()
            );
        }

        Invoice invoice = convertToEntity(request);
        List<PreparedItem> preparedItems = new ArrayList<>();
        List<StockRequest> stockRequests = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (InvoiceItemDTO itemDTO : request.getItems()) {
            if (itemDTO == null || itemDTO.getWarehouseId() == null
                    || itemDTO.getQuantity() == null
                    || itemDTO.getQuantity().signum() <= 0) {
                throw new BusinessRuleException(
                        "Each item needs a warehouse and a positive quantity"
                );
            }

            InvoiceItem item = invoiceItemService.convertToEntity(itemDTO);
            BigDecimal unitPrice = getUnitPrice(invoice, item.getProduct());

            BigDecimal itemDiscount = item.getDiscount() == null
                    ? BigDecimal.ZERO
                    : item.getDiscount();

            if (itemDiscount.signum() < 0) {
                throw new BusinessRuleException(
                        "Item discount cannot be negative"
                );
            }

            BigDecimal gross = unitPrice.multiply(
                    item.getQuantity()
            );

            if (itemDiscount.compareTo(gross) > 0) {
                throw new BusinessRuleException(
                        "Item discount cannot exceed the item amount"
                );
            }

            item.setUnitPrice(unitPrice);
            item.setDiscount(itemDiscount);
            item.setLineTotal(gross.subtract(itemDiscount));

            StockKey key = new StockKey(
                    itemDTO.getWarehouseId(),
                    item.getProduct().getId()
            );

            StockRequest stockRequest =
                    findOrCreateStockRequest(stockRequests, key);
            stockRequest.addQuantity(item.getQuantity());

            preparedItems.add(new PreparedItem(item, stockRequest));
            subtotal = subtotal.add(item.getLineTotal());
        }

        stockRequests.sort(
                Comparator.comparing(
                                (StockRequest stockRequest) ->
                                        stockRequest.key().warehouseId()
                        )
                        .thenComparing(stockRequest ->
                                stockRequest.key().productId())
        );

        lockAndValidateStock(stockRequests, invoice.getDirection());

        BigDecimal invoiceDiscount = invoice.getDiscount();
        if (invoiceDiscount.signum() < 0
                || invoiceDiscount.compareTo(subtotal) > 0) {
            throw new BusinessRuleException(
                    "Invoice discount cannot exceed the invoice subtotal"
            );
        }

        invoice.setSubtotal(subtotal);
        invoice.setTotal(subtotal.subtract(invoiceDiscount));

        Invoice savedInvoice = invoiceRepository.save(invoice);
        List<InvoiceItem> savedItems = new ArrayList<>();

        for (PreparedItem preparedItem : preparedItems) {
            InvoiceItem item = preparedItem.item();
            item.setInvoice(savedInvoice);
            savedItems.add(invoiceItemRepository.save(item));
        }

        for (StockRequest stockRequest : stockRequests) {
            WarehouseStock stock = stockRequest.stock();
            stock.setQuantity(stock.getQuantity().add(stockDelta(invoice.getDirection(), stockRequest.quantity())));
            if (invoice.getDirection() == InvoiceDirection.PURCHASE && invoice.getCustomer() != null) {
                stock.setValuationSupplierId(invoice.getCustomer().getId());
            }
        }

        for (int i = 0; i < preparedItems.size(); i++) {
            PreparedItem preparedItem = preparedItems.get(i);
            InvoiceItem savedItem = savedItems.get(i);

            InventoryMovement movement = new InventoryMovement();
            movement.setProduct(savedItem.getProduct());
            movement.setWarehouse(
                    preparedItem.stockRequest().stock().getWarehouse()
            );
            movement.setInvoiceItem(savedItem);
            movement.setType(movementType(invoice.getDirection()));
            movement.setQuantity(savedItem.getQuantity());
            movement.setCreatedAt(LocalDateTime.now());
            movement.setNotes("Invoice " + savedInvoice.getInvoiceNumber());

            movementRepository.save(movement);
        }

        return convertToDTO(savedInvoice);
    }

    @Transactional
    public InvoiceDTO createRetailInvoice(RetailInvoiceRequestDTO request) {
        if (request == null || request.getInvoice() == null
                || request.getPayments() == null || request.getPayments().isEmpty()) {
            throw new BusinessRuleException(
                    "Retail invoice and at least one payment are required"
            );
        }
        if (request.getInvoice().getCustomerId() != null
                || request.getInvoice().getType() != InvoiceType.SMALL_WHOLESALE
                || request.getInvoice().getDirection() == InvoiceDirection.PURCHASE) {
            throw new BusinessRuleException(
                    "The retail sales flow requires a customer-free retail invoice"
            );
        }

        InvoiceDTO savedInvoice = create(request.getInvoice());
        BigDecimal paid = BigDecimal.ZERO;
        for (var payment : request.getPayments()) {
            if (payment == null
                    || payment.getType() != com.baba.enums.TransactionType.INCOME
                    || payment.getAmount() == null
                    || payment.getAmount().signum() <= 0) {
                throw new BusinessRuleException(
                        "Each retail payment must be a positive income transaction"
                );
            }
            paid = paid.add(payment.getAmount());
        }
        if (paid.compareTo(savedInvoice.getTotal()) != 0) {
            throw new BusinessRuleException(
                    "Retail payments must equal the invoice total"
            );
        }

        for (var payment : request.getPayments()) {
            transactionService.createRetailTransaction(savedInvoice.getId(), payment);
        }
        return confirmInvoice(savedInvoice.getId());
    }

    @Transactional
    public InvoiceDTO updateInvoice(Long invoiceId, InvoiceDTO request) {
        if (request == null || request.getItems() == null
                || request.getItems().isEmpty()) {
            throw new BusinessRuleException(
                    "Invoice must contain at least one item"
            );
        }

        Invoice invoice = findInvoiceForUpdate(invoiceId);
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessRuleException(
                    "A cancelled invoice cannot be edited"
            );
        }

        String invoiceNumber = request.getInvoiceNumber() == null
                ? invoice.getInvoiceNumber()
                : request.getInvoiceNumber().trim();
        if (invoiceNumber.isBlank()) {
            throw new BusinessRuleException("Invoice number is required");
        }
        if (invoiceRepository.existsByInvoiceNumberAndIdNot(
                invoiceNumber, invoiceId)) {
            throw new DuplicateResourceException(
                    "Invoice number already exists: " + invoiceNumber
            );
        }
        if (request.getDirection() != null && request.getDirection() != invoice.getDirection()) {
            throw new BusinessRuleException("لا يمكن تغيير اتجاه الفاتورة بعد إنشائها.");
        }
        if (request.getCustomerId() != null
                && (invoice.getCustomer() == null
                || !request.getCustomerId().equals(invoice.getCustomer().getId()))) {
            throw new BusinessRuleException(
                    "Customer cannot be changed while editing an invoice"
            );
        }
        if (request.getType() != null && request.getType() != invoice.getType()) {
            throw new BusinessRuleException(
                    "Invoice type cannot be changed while editing an invoice"
            );
        }
        invoice.setUseCustomerPrices(invoice.getType() == InvoiceType.BIG_WHOLESALE
                && invoice.getCustomer() != null
                && invoice.getCustomer().hasFixedPrices());

        List<InvoiceItem> existingItems =
                invoiceItemRepository.findByInvoiceId(invoiceId);
        List<PreparedItem> preparedItems = new ArrayList<>();
        List<StockRequest> stockRequests = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (InvoiceItemDTO itemDTO : request.getItems()) {
            if (itemDTO == null || itemDTO.getWarehouseId() == null
                    || itemDTO.getQuantity() == null
                    || itemDTO.getQuantity().signum() <= 0) {
                throw new BusinessRuleException(
                        "Each item needs a warehouse and a positive quantity"
                );
            }

            if (itemDTO.getId() != null) {
                for (PreparedItem prepared : preparedItems) {
                    if (itemDTO.getId().equals(prepared.item().getId())) {
                        throw new BusinessRuleException(
                                "The same invoice item cannot be added twice"
                        );
                    }
                }
            }

            InvoiceItem existingItem = findInvoiceItem(existingItems, itemDTO.getId());
            if (itemDTO.getId() != null && existingItem == null) {
                throw new BusinessRuleException(
                        "Invoice item does not belong to this invoice: " + itemDTO.getId()
                );
            }

            if (existingItem != null && existingItem.getReturnedQuantity().compareTo(BigDecimal.ZERO) > 0) {
                if (!existingItem.getProduct().getId().equals(itemDTO.getProductId())) {
                    throw new BusinessRuleException("لا يمكن تغيير صنف له مرتجع مسجل.");
                }
                if (itemDTO.getQuantity().compareTo(existingItem.getReturnedQuantity()) < 0) {
                    throw new BusinessRuleException("كمية الفاتورة لا يمكن أن تقل عن الكمية المرتجعة بالفعل.");
                }
            }

            InvoiceItem values = invoiceItemService.convertToEntity(itemDTO);
            InvoiceItem item = existingItem == null ? values : existingItem;
            item.setInvoice(invoice);
            item.setProduct(values.getProduct());
            item.setProductName(values.getProductName());
            item.setQuantity(values.getQuantity());
            item.setDiscount(values.getDiscount());
            item.setNotes(values.getNotes());
            item.setActive(true);

            BigDecimal unitPrice = getUnitPrice(invoice, item.getProduct());
            BigDecimal itemDiscount = item.getDiscount() == null
                    ? BigDecimal.ZERO
                    : item.getDiscount();
            BigDecimal gross = unitPrice.multiply(
                    item.getQuantity()
            );
            if (itemDiscount.signum() < 0 || itemDiscount.compareTo(gross) > 0) {
                throw new BusinessRuleException(
                        "Item discount cannot exceed the item amount"
                );
            }

            item.setUnitPrice(unitPrice);
            item.setLineTotal(gross.subtract(itemDiscount));
            StockKey key = new StockKey(
                    itemDTO.getWarehouseId(), item.getProduct().getId()
            );
            StockRequest stockRequest = findOrCreateStockRequest(stockRequests, key);
            stockRequest.addQuantity(item.getQuantity());
            preparedItems.add(new PreparedItem(item, stockRequest));
            subtotal = subtotal.add(item.getLineTotal());
        }

        for (InvoiceItem existingItem : existingItems) {
            if (existingItem.getReturnedQuantity().compareTo(BigDecimal.ZERO) > 0
                    && preparedItems.stream().noneMatch(prepared -> existingItem.getId().equals(prepared.item().getId()))) {
                throw new BusinessRuleException("لا يمكن حذف صنف عليه مرتجع مسجل.");
            }
        }

        // Reverse the old invoice's net stock effect, preserving its movement history.
        reverseInvoiceMovements(invoice, existingItems);
        for (InvoiceItem existingItem : existingItems) {
            if (preparedItems.stream().noneMatch(prepared -> existingItem.getId().equals(prepared.item().getId()))) {
                if (invoice.getDirection() == InvoiceDirection.PURCHASE) clearPurchaseSupplier(invoice, List.of(existingItem));
                existingItem.setActive(false);
            }
        }

        stockRequests.sort(
                Comparator.comparing(
                                (StockRequest stockRequest) ->
                                        stockRequest.key().warehouseId()
                        )
                        .thenComparing(stockRequest ->
                                stockRequest.key().productId())
        );
        lockAndValidateStock(stockRequests, invoice.getDirection());

        BigDecimal discount = request.getDiscount() == null
                ? invoice.getDiscount()
                : request.getDiscount();
        if (discount == null || discount.signum() < 0
                || discount.compareTo(subtotal) > 0) {
            throw new BusinessRuleException(
                    "Invoice discount cannot exceed the invoice subtotal"
            );
        }

        invoice.setInvoiceNumber(invoiceNumber);
        if (request.getCreatedAt() != null) {
            invoice.setCreatedAt(request.getCreatedAt());
        }
        invoice.setDiscount(discount);
        invoice.setSubtotal(subtotal);
        invoice.setTotal(subtotal.subtract(discount));
        if (request.getNotes() != null) {
            invoice.setNotes(request.getNotes());
        }

        List<InvoiceItem> savedItems = new ArrayList<>();
        for (PreparedItem preparedItem : preparedItems) {
            InvoiceItem item = preparedItem.item();
            item.setInvoice(invoice);
            savedItems.add(invoiceItemRepository.save(item));
        }
        invoiceRepository.save(invoice);

        for (StockRequest stockRequest : stockRequests) {
            WarehouseStock stock = stockRequest.stock();
            stock.setQuantity(stock.getQuantity().add(stockDelta(invoice.getDirection(), stockRequest.quantity())));
            if (invoice.getDirection() == InvoiceDirection.PURCHASE && invoice.getCustomer() != null) {
                stock.setValuationSupplierId(invoice.getCustomer().getId());
            }
        }

        for (int i = 0; i < preparedItems.size(); i++) {
            PreparedItem preparedItem = preparedItems.get(i);
            InvoiceItem savedItem = savedItems.get(i);

            InventoryMovement movement = new InventoryMovement();
            movement.setProduct(savedItem.getProduct());
            movement.setWarehouse(preparedItem.stockRequest().stock().getWarehouse());
            movement.setInvoiceItem(savedItem);
            movement.setType(movementType(invoice.getDirection()));
            movement.setQuantity(savedItem.getQuantity());
            movement.setCreatedAt(LocalDateTime.now());
            movement.setNotes("Edited invoice " + invoice.getInvoiceNumber());
            movementRepository.save(movement);
        }

        return convertToDTO(invoice);
    }

    @Transactional
    public InvoiceDTO confirmInvoice(Long invoiceId) {
        Invoice invoice = findInvoiceForUpdate(invoiceId);

        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessRuleException(
                    "A cancelled invoice cannot be confirmed"
            );
        }

        // Confirmation is idempotent and never deducts stock again.
        if (invoice.getStatus() != InvoiceStatus.CONFIRMED) {
            invoice.setStatus(InvoiceStatus.CONFIRMED);
            invoice = invoiceRepository.save(invoice);
        }

        return convertToDTO(invoice);
    }

    @Transactional
    public InvoiceDTO cancelInvoice(Long invoiceId) {
        Invoice invoice = findInvoiceForUpdate(invoiceId);

        // The invoice row lock makes repeated/concurrent cancellation safe.
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            return convertToDTO(invoice);
        }

        if (stockReturnWasteService.hasReturnsForInvoice(invoiceId)) {
            throw new BusinessRuleException("احذف عمليات المرتجع المرتبطة بالفاتورة أولًا قبل إلغائها.");
        }

        List<InvoiceItem> items = invoiceItemRepository.findByInvoiceId(invoiceId);
        reverseInvoiceNetMovements(invoice, items);

        // No OUT movement means this invoice did not deduct stock to restore.
        invoice.setStatus(InvoiceStatus.CANCELLED);
        invoiceRepository.save(invoice);
        if (invoice.getDirection() == InvoiceDirection.PURCHASE) clearPurchaseSupplier(invoice, items);

        return convertToDTO(invoice);
    }

    @Transactional
    public InvoiceDTO deleteInvoice(Long invoiceId) {
        Invoice invoice = findInvoiceForUpdate(invoiceId);
        List<InvoiceItem> items = invoiceItemRepository.findByInvoiceId(invoiceId);

        stockReturnWasteService.deleteForInvoiceItems(items.stream().map(InvoiceItem::getId).toList());

        transactionService.deleteTransactionsForInvoice(invoiceId);
        receiptRepository.deleteAll(receiptRepository.findByInvoiceId(invoiceId));
        receiptRepository.flush();

        if (invoice.getStatus() != InvoiceStatus.CANCELLED) {
            reverseInvoiceNetMovements(invoice, items);
        }
        if (invoice.getDirection() == InvoiceDirection.PURCHASE) clearPurchaseSupplier(invoice, items);
        for (InvoiceItem item : items) {
            movementRepository.deleteAll(movementRepository.findByInvoiceItemId(item.getId()));
        }
        invoiceItemRepository.deleteAll(items);
        invoiceItemRepository.flush();
        invoiceRepository.delete(invoice);
        invoiceRepository.flush();
        return null;
    }

    private void clearPurchaseSupplier(Invoice invoice, List<InvoiceItem> items) {
        if (invoice.getCustomer() == null) return;
        Long supplierId = invoice.getCustomer().getId();
        for (InvoiceItem item : items) {
            for (InventoryMovement movement : movementRepository.findByInvoiceItemId(item.getId())) {
                warehouseStockRepository.findByWarehouseIdAndProductId(
                        movement.getWarehouse().getId(), item.getProduct().getId())
                        .filter(stock -> supplierId.equals(stock.getValuationSupplierId()))
                        .ifPresent(stock -> stock.setValuationSupplierId(null));
            }
        }
    }

    @Transactional
    public void deleteInvoicesForCustomer(Long customerId) {
        if (customerId == null) {
            throw new BusinessRuleException("Customer ID is required");
        }
        List<Invoice> customerInvoices = invoiceRepository.findByCustomerId(customerId);
        List<Long> customerItemIds = customerInvoices.stream()
                .flatMap(invoice -> invoiceItemRepository.findByInvoiceId(invoice.getId()).stream())
                .map(InvoiceItem::getId).toList();
        stockReturnWasteService.deleteForInvoiceItems(customerItemIds);
        for (Invoice invoice : customerInvoices) {
            List<InvoiceItem> items = invoiceItemRepository.findByInvoiceId(invoice.getId());
            if (invoice.getDirection() == InvoiceDirection.PURCHASE) clearPurchaseSupplier(invoice, items);

            // Cancelled invoices already returned their net stock when they were cancelled.
            if (invoice.getStatus() != InvoiceStatus.CANCELLED) {
                reverseInvoiceNetMovements(invoice, items);
            }

            for (InvoiceItem item : items) {
                movementRepository.deleteAll(
                        movementRepository.findByInvoiceItemId(item.getId())
                );
            }
            invoiceItemRepository.deleteAll(items);
        }
        invoiceItemRepository.flush();
        invoiceRepository.deleteAll(customerInvoices);
        invoiceRepository.flush();
    }

    @Transactional
    public InvoiceDTO updateInvoiceItem(Long invoiceId, Long itemId, InvoiceItemDTO itemDTO) {
        Invoice invoice = findInvoiceForUpdate(invoiceId);
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled invoice cannot be edited");
        }
        InvoiceDTO request = convertToDTO(invoice);
        InvoiceItemDTO replacement = null;
        for (InvoiceItemDTO currentItem : request.getItems()) {
            if (itemId != null && itemId.equals(currentItem.getId())) {
                replacement = currentItem;
                break;
            }
        }
        if (replacement == null) {
            throw new ResourceNotFoundException(
                    "Invoice item not found: " + itemId
            );
        }
        if (replacement.getReturnedQuantity() != null && replacement.getReturnedQuantity().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal requestedQuantity = itemDTO == null || itemDTO.getQuantity() == null
                    ? replacement.getQuantity() : itemDTO.getQuantity();
            if (itemDTO != null && itemDTO.getProductId() != null
                    && !itemDTO.getProductId().equals(replacement.getProductId())) {
                throw new BusinessRuleException("لا يمكن تغيير صنف له مرتجع مسجل.");
            }
            if (requestedQuantity.compareTo(replacement.getReturnedQuantity()) < 0) {
                throw new BusinessRuleException("كمية الفاتورة لا يمكن أن تقل عن الكمية المرتجعة بالفعل.");
            }
        }
        if (itemDTO == null) {
            throw new BusinessRuleException("Invoice item data is required");
        }

        // Saving only a note must not reverse and recreate invoice stock movements.
        BigDecimal requestedDiscount = itemDTO.getDiscount() == null
                ? BigDecimal.ZERO
                : itemDTO.getDiscount();
        BigDecimal currentDiscount = replacement.getDiscount() == null
                ? BigDecimal.ZERO
                : replacement.getDiscount();
        if (itemDTO.getProductId() != null
                && itemDTO.getProductId().equals(replacement.getProductId())
                && itemDTO.getWarehouseId() != null
                && itemDTO.getWarehouseId().equals(replacement.getWarehouseId())
                && itemDTO.getQuantity() != null
                && itemDTO.getQuantity().compareTo(replacement.getQuantity()) == 0
                && requestedDiscount.compareTo(currentDiscount) == 0) {
            InvoiceItem entity = findInvoiceItem(
                    invoiceItemRepository.findByInvoiceId(invoiceId), itemId
            );
            entity.setNotes(itemDTO.getNotes());
            invoiceItemRepository.save(entity);
            return convertToDTO(invoice);
        }

        itemDTO.setId(itemId);
        for (int i = 0; i < request.getItems().size(); i++) {
            if (itemId.equals(request.getItems().get(i).getId())) {
                request.getItems().set(i, itemDTO);
                break;
            }
        }
        return updateInvoice(invoiceId, request);
    }

    @Transactional
    public InvoiceDTO deleteInvoiceItem(Long invoiceId, Long itemId) {
        Invoice invoice = findInvoiceForUpdate(invoiceId);
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled invoice cannot be edited");
        }
        InvoiceDTO request = convertToDTO(invoice);
        InvoiceItem entity = findInvoiceItem(invoiceItemRepository.findByInvoiceId(invoiceId), itemId);
        if (entity != null && entity.getReturnedQuantity().compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessRuleException("لا يمكن حذف صنف عليه مرتجع مسجل.");
        }
        boolean removed = request.getItems().removeIf(
                item -> itemId != null && itemId.equals(item.getId())
        );
        if (!removed) {
            throw new ResourceNotFoundException(
                    "Invoice item not found: " + itemId
            );
        }
        if (request.getItems().isEmpty()) {
            throw new BusinessRuleException(
                    "The last item cannot be removed; cancel the invoice instead"
            );
        }
        return updateInvoice(invoiceId, request);
    }

    public Invoice convertToEntity(InvoiceDTO dto) {
        if (dto == null) {
            throw new BusinessRuleException("Invoice data is required");
        }

        InvoiceDirection direction = dto.getDirection() == null
                ? InvoiceDirection.SALE : dto.getDirection();
        Customer customer = null;
        InvoiceType actualType;

        if (direction == InvoiceDirection.PURCHASE) {
            if (dto.getCustomerId() == null) {
                throw new BusinessRuleException("اختار العميل الذي تشتري منه.");
            }
            customer = customerRepository.findById(dto.getCustomerId())
                    .orElseThrow(() -> new ResourceNotFoundException("العميل المحدد غير موجود."));
            if (!customer.isVisible() || customer.getCategory() == null) {
                throw new BusinessRuleException("العميل المحدد غير متاح للشراء.");
            }
            actualType = InvoiceType.valueOf(customer.getCategory().name());
        } else if (dto.getCustomerId() == null) {
            if (dto.getType() != InvoiceType.SMALL_WHOLESALE) {
                throw new BusinessRuleException(
                        "A customer is required for big and medium invoices"
                );
            }
            actualType = InvoiceType.SMALL_WHOLESALE;
        } else {
            customer = customerRepository.findById(dto.getCustomerId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Customer not found: " + dto.getCustomerId()
                    ));

            if (!customer.isVisible()) {
                throw new BusinessRuleException(
                        "Hidden customer cannot be used for a new invoice"
                );
            }

            CustomerCategory category = customer.getCategory();
            if (category == null) {
                throw new BusinessRuleException(
                        "Customer category is required"
                );
            }

            actualType = InvoiceType.valueOf(category.name());
            if (dto.getType() != null && dto.getType() != actualType) {
                throw new BusinessRuleException(
                        "Invoice type does not match the customer's category"
                );
            }
        }

        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber(dto.getInvoiceNumber());
        invoice.setCustomer(customer);
        invoice.setType(actualType);
        invoice.setDirection(direction);
        invoice.setUseCustomerPrices(actualType == InvoiceType.BIG_WHOLESALE
                && customer != null
                && customer.hasFixedPrices());
        invoice.setStatus(direction == InvoiceDirection.SALE && actualType != InvoiceType.SMALL_WHOLESALE
                ? InvoiceStatus.DRAFT : InvoiceStatus.CONFIRMED);
        invoice.setCreatedAt(LocalDateTime.now());
        invoice.setDiscount(dto.getDiscount() == null
                ? BigDecimal.ZERO
                : dto.getDiscount());
        invoice.setNotes(dto.getNotes());

        return invoice;
    }

    @Transactional(readOnly = true)
    public InvoiceDTO convertToDTO(Invoice invoice) {
        return convertToDTO(invoice, invoiceItemRepository.findByInvoiceIdAndActiveTrue(invoice.getId()));
    }

    private InvoiceDTO convertToDTO(Invoice invoice, List<InvoiceItem> invoiceItems) {
        Map<Long, Long> warehouseIds = invoiceItemService.warehouseIds(invoiceItems);
        return convertToDTOWithItemDTOs(invoice, invoiceItems.stream()
                .map(item -> invoiceItemService.convertToDTO(item, warehouseIds.get(item.getId()))).toList());
    }

    private List<InvoiceDTO> convertInvoiceList(List<Invoice> invoices) {
        if (invoices.isEmpty()) return List.of();
        List<Long> invoiceIds = invoices.stream().map(Invoice::getId).toList();
        List<InvoiceItem> items = invoiceItemRepository.findByInvoiceIdInAndActiveTrue(invoiceIds)
                .stream().sorted(Comparator.comparing(InvoiceItem::getId)).toList();
        Map<Long, Long> warehouseIds = invoiceItemService.warehouseIds(items);
        Map<Long, List<InvoiceItemDTO>> itemsByInvoice = new java.util.HashMap<>();
        for (InvoiceItem item : items) {
            itemsByInvoice.computeIfAbsent(item.getInvoice().getId(), ignored -> new ArrayList<>())
                    .add(invoiceItemService.convertToDTO(item, warehouseIds.get(item.getId())));
        }
        return invoices.stream().map(invoice -> convertToDTOWithItemDTOs(
                invoice, itemsByInvoice.getOrDefault(invoice.getId(), List.of()))).toList();
    }

    private InvoiceDTO convertToDTOWithItemDTOs(Invoice invoice, List<InvoiceItemDTO> itemDTOs) {
        InvoiceDTO dto = new InvoiceDTO();
        dto.setId(invoice.getId());
        dto.setInvoiceNumber(invoice.getInvoiceNumber());
        if (invoice.getCustomer() != null) {
            dto.setCustomerId(invoice.getCustomer().getId());
            dto.setCustomerName(invoice.getCustomer().getName());
        }
        dto.setType(invoice.getType());
        dto.setDirection(invoice.getDirection());
        dto.setStatus(invoice.getStatus());
        dto.setCreatedAt(invoice.getCreatedAt());
        dto.setSubtotal(invoice.getSubtotal());
        dto.setDiscount(invoice.getDiscount());
        dto.setTotal(invoice.getTotal());
        dto.setNotes(invoice.getNotes());

        dto.setItems(itemDTOs);

        return dto;
    }

    private BigDecimal getUnitPrice(Invoice invoice, Product product) {
        if (invoice.getDirection() == InvoiceDirection.PURCHASE) {
            return productService.getPurchasePriceForCustomer(invoice.getCustomer(), product);
        }
        CustomerCategory category = CustomerCategory.valueOf(
                invoice.getType().name()
        );
        return productService.getApplicablePrice(
                category,
                invoice.getCustomer(),
                product,
                invoice.isUseCustomerPrices()
        );
    }

    private Invoice findInvoiceForUpdate(Long invoiceId) {
        if (invoiceId == null) {
            throw new BusinessRuleException("Invoice ID is required");
        }

        return invoiceRepository.findByIdForUpdate(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Invoice not found: " + invoiceId
                ));
    }

    private InvoiceItem findInvoiceItem(List<InvoiceItem> items, Long itemId) {
        if (itemId == null) return null;
        for (InvoiceItem item : items) {
            if (itemId.equals(item.getId())) return item;
        }
        return null;
    }

    private void reverseInvoiceMovements(Invoice invoice, List<InvoiceItem> items) {
        List<InvoiceStockNet> stockNets = new ArrayList<>();
        for (InvoiceItem item : items) {
            for (InventoryMovement movement :
                    movementRepository.findByInvoiceItemId(item.getId())) {
                if (movement.getType() == MovementType.ADJUSTMENT) {
                    throw new BusinessRuleException(
                            "Invoice cannot be edited while it has adjustment movements"
                    );
                }
                InvoiceStockNet stockNet = findOrCreateStockNet(
                        stockNets,
                        movement.getWarehouse(),
                        movement.getProduct(),
                        movement.getInvoiceItem()
                );
                stockNet.add(movement.getType() == MovementType.IN
                        ? movement.getQuantity()
                        : movement.getQuantity().negate());
            }

        }

        stockNets.sort(
                Comparator.comparing((InvoiceStockNet net) -> net.warehouse().getId())
                        .thenComparing(net -> net.product().getId())
        );
        for (InvoiceStockNet net : stockNets) {
            if (net.quantity().signum() == 0) continue;

            BigDecimal reverseQuantity = net.quantity().negate();
            MovementType reverseType = reverseQuantity.signum() > 0
                    ? MovementType.IN
                    : MovementType.OUT;
            BigDecimal quantity = reverseQuantity.abs();
            WarehouseStock stock = findStockForUpdate(
                    net.warehouse().getId(),
                    net.product().getId()
            );
            applyMovement(stock, reverseType, quantity);

            InventoryMovement correction = new InventoryMovement();
            correction.setProduct(net.product());
            correction.setWarehouse(net.warehouse());
            correction.setInvoiceItem(net.invoiceItem());
            correction.setType(reverseType);
            correction.setQuantity(quantity);
            correction.setCreatedAt(LocalDateTime.now());
            correction.setNotes("Stock correction for edited invoice "
                    + invoice.getInvoiceNumber());
            movementRepository.save(correction);
        }
    }

    private void reverseInvoiceNetMovements(Invoice invoice, List<InvoiceItem> items) {
        List<InvoiceStockNet> stockNets = new ArrayList<>();
        for (InvoiceItem item : items) {
            for (InventoryMovement movement :
                    movementRepository.findByInvoiceItemId(item.getId())) {
                if (movement.getType() == MovementType.ADJUSTMENT) {
                    throw new BusinessRuleException(
                            "Invoice cannot be cancelled while it has adjustment movements"
                    );
                }
                InvoiceStockNet stockNet = findOrCreateStockNet(
                        stockNets,
                        movement.getWarehouse(),
                        movement.getProduct(),
                        movement.getInvoiceItem()
                );
                stockNet.add(movement.getType() == MovementType.IN
                        ? movement.getQuantity()
                        : movement.getQuantity().negate());
            }
        }

        stockNets.sort(
                Comparator.comparing((InvoiceStockNet net) -> net.warehouse().getId())
                        .thenComparing(net -> net.product().getId())
        );
        for (InvoiceStockNet net : stockNets) {
            if (net.quantity().signum() == 0) continue;

            BigDecimal reverseQuantity = net.quantity().negate();
            WarehouseStock stock = findStockForUpdate(
                    net.warehouse().getId(), net.product().getId()
            );
            MovementType reverseType = reverseQuantity.signum() > 0
                    ? MovementType.IN
                    : MovementType.OUT;
            BigDecimal quantity = reverseQuantity.abs();
            applyMovement(stock, reverseType, quantity);

            InventoryMovement returnedMovement = new InventoryMovement();
            returnedMovement.setProduct(net.product());
            returnedMovement.setWarehouse(net.warehouse());
            returnedMovement.setType(reverseType);
            returnedMovement.setQuantity(quantity);
            returnedMovement.setCreatedAt(LocalDateTime.now());
            returnedMovement.setNotes(
                    "Cancellation of invoice " + invoice.getInvoiceNumber()
            );
            movementRepository.save(returnedMovement);
        }
    }

    private InvoiceStockNet findOrCreateStockNet(
            List<InvoiceStockNet> stockNets,
            Warehouse warehouse,
            Product product,
            InvoiceItem invoiceItem
    ) {
        for (InvoiceStockNet stockNet : stockNets) {
            if (stockNet.warehouse().getId().equals(warehouse.getId())
                    && stockNet.product().getId().equals(product.getId())) {
                return stockNet;
            }
        }
        InvoiceStockNet stockNet = new InvoiceStockNet(
                warehouse, product, invoiceItem
        );
        stockNets.add(stockNet);
        return stockNet;
    }

    private void applyMovement(
            WarehouseStock stock,
            MovementType type,
            BigDecimal quantity
    ) {
        if (type == MovementType.IN) {
            stock.setQuantity(stock.getQuantity().add(quantity));
            return;
        }
        if (stock.getQuantity().compareTo(quantity) < 0) {
            throw new InsufficientStockException(
                    stock.getProduct().getId(),
                    stock.getWarehouse().getId(),
                    quantity,
                    stock.getQuantity()
            );
        }
        stock.setQuantity(stock.getQuantity().subtract(quantity));
    }

    private void lockAndValidateStock(List<StockRequest> stockRequests, InvoiceDirection direction) {
        for (StockRequest request : stockRequests) {
            StockKey key = request.key();
            Warehouse lockedWarehouse = direction == InvoiceDirection.PURCHASE
                    ? warehouseRepository.findByIdForUpdate(key.warehouseId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Warehouse not found: " + key.warehouseId()))
                    : null;

            WarehouseStock stock = warehouseStockRepository
                    .findByWarehouseIdAndProductIdForUpdate(
                            key.warehouseId(),
                            key.productId()
                    )
                    .orElseGet(() -> {
                        if (direction != InvoiceDirection.PURCHASE) {
                            throw new InsufficientStockException(key.productId(), key.warehouseId(), request.quantity(), BigDecimal.ZERO);
                        }
                        WarehouseStock newStock = new WarehouseStock();
                        newStock.setWarehouse(lockedWarehouse);
                        newStock.setProduct(productRepository.getReferenceById(key.productId()));
                        newStock.setQuantity(BigDecimal.ZERO);
                        return warehouseStockRepository.save(newStock);
                    });

            if (direction == InvoiceDirection.SALE && stock.getQuantity().compareTo(request.quantity()) < 0) {
                throw new InsufficientStockException(
                        key.productId(),
                        key.warehouseId(),
                        request.quantity(),
                        stock.getQuantity()
                );
            }

            request.setStock(stock);
        }
    }

    private BigDecimal stockDelta(InvoiceDirection direction, BigDecimal quantity) {
        return direction == InvoiceDirection.PURCHASE ? quantity : quantity.negate();
    }

    private MovementType movementType(InvoiceDirection direction) {
        return direction == InvoiceDirection.PURCHASE ? MovementType.IN : MovementType.OUT;
    }

    private WarehouseStock findStockForUpdate(Long warehouseId, Long productId) {
        return warehouseStockRepository
                .findByWarehouseIdAndProductIdForUpdate(warehouseId, productId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Stock record not found for product " + productId
                                + " in warehouse " + warehouseId
                ));
    }

    private StockRequest findOrCreateStockRequest(
            List<StockRequest> stockRequests,
            StockKey key
    ) {
        for (StockRequest request : stockRequests) {
            if (request.key().equals(key)) {
                return request;
            }
        }

        StockRequest newRequest = new StockRequest(key);
        stockRequests.add(newRequest);
        return newRequest;
    }

    private record StockKey(Long warehouseId, Long productId) {}

    private static class InvoiceStockNet {
        private final Warehouse warehouse;
        private final Product product;
        private final InvoiceItem invoiceItem;
        private BigDecimal quantity = BigDecimal.ZERO;

        private InvoiceStockNet(
                Warehouse warehouse,
                Product product,
                InvoiceItem invoiceItem
        ) {
            this.warehouse = warehouse;
            this.product = product;
            this.invoiceItem = invoiceItem;
        }

        private Warehouse warehouse() { return warehouse; }
        private Product product() { return product; }
        private InvoiceItem invoiceItem() { return invoiceItem; }
        private BigDecimal quantity() { return quantity; }
        private void add(BigDecimal quantity) { this.quantity = this.quantity.add(quantity); }
    }

    private record PreparedItem(
            InvoiceItem item,
            StockRequest stockRequest
    ) {}

    private static class StockRequest {
        private final StockKey key;
        private BigDecimal quantity = BigDecimal.ZERO;
        private WarehouseStock stock;

        private StockRequest(StockKey key) {
            this.key = key;
        }

        private StockKey key() {
            return key;
        }

        private BigDecimal quantity() {
            return quantity;
        }

        private WarehouseStock stock() {
            return stock;
        }

        private void addQuantity(BigDecimal quantity) {
            this.quantity = this.quantity.add(quantity);
        }

        private void setStock(WarehouseStock stock) {
            this.stock = stock;
        }
    }
}
