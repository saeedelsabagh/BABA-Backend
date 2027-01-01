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
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ReceiptRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import com.baba.time.CairoTime;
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

    public record InvoiceSummaryTotal(long count, BigDecimal total) {}

    @Transactional(readOnly = true)
    public InvoiceSummaryTotal getInvoiceSummaryTotal(String keyword, InvoiceStatus status,
                                                      InvoiceType type, InvoiceDirection direction,
                                                      boolean excludeRetailSales,
                                                      boolean excludeCancelled,
                                                      Long customerId, LocalDate fromDate,
                                                      LocalDate toDate) {
        LocalDateTime from = fromDate == null ? null : fromDate.atStartOfDay();
        LocalDateTime toExclusive = toDate == null ? null : toDate.plusDays(1).atStartOfDay();
        Object[] row = invoiceRepository.summarizePage(
                keyword == null ? "" : keyword.trim(), status, type, direction,
                excludeRetailSales, excludeCancelled, customerId, from, toExclusive).get(0);
        return new InvoiceSummaryTotal(((Number) row[0]).longValue(),
                row[1] == null ? BigDecimal.ZERO : (BigDecimal) row[1]);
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
        if (request == null) request = new InvoiceDTO();
        if (request.getItems() == null) request.setItems(new ArrayList<>());
        Invoice invoice = convertToEntity(request);
        List<PreparedItem> preparedItems = new ArrayList<>();
        List<StockRequest> stockRequests = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (InvoiceItemDTO itemDTO : request.getItems()) {
            if (itemDTO == null) continue;
            if (itemDTO.getWarehouseId() == null || itemDTO.getProductId() == null) {
                throw new BusinessRuleException("Each item needs a product and a warehouse");
            }
            InvoiceItem item = invoiceItemService.convertToEntity(itemDTO);
            BigDecimal unitPrice = itemDTO.getUnitPrice() == null
                    ? getUnitPrice(invoice, item.getProduct()) : itemDTO.getUnitPrice();
            BigDecimal itemDiscount = item.getDiscount() == null
                    ? BigDecimal.ZERO : item.getDiscount();
            BigDecimal gross = unitPrice.multiply(
                    item.getQuantity() == null ? BigDecimal.ZERO : item.getQuantity()
            );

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

        // Duplicate lines were already summed per warehouse/product in
        // stockRequests. A cancelled invoice deducts nothing, so it is
        // not checked; every other sale (wholesale draft/confirmed and
        // retail, which goes through here) is checked before saving.
        lockAndValidateStock(stockRequests, invoice.getDirection(),
                invoice.getStatus() != InvoiceStatus.CANCELLED);

        BigDecimal invoiceDiscount = invoice.getDiscount() == null
                ? BigDecimal.ZERO : invoice.getDiscount();
        invoice.setDiscount(invoiceDiscount);

        invoice.setSubtotal(subtotal);
        invoice.setTotal(subtotal.subtract(invoiceDiscount));

        Invoice savedInvoice = invoiceRepository.save(invoice);
        List<InvoiceItem> savedItems = new ArrayList<>();

        for (PreparedItem preparedItem : preparedItems) {
            InvoiceItem item = preparedItem.item();
            item.setInvoice(savedInvoice);
            savedItems.add(invoiceItemRepository.save(item));
        }

        boolean cancelled = savedInvoice.getStatus() == InvoiceStatus.CANCELLED;
        for (StockRequest stockRequest : stockRequests) {
            if (cancelled) break;
            WarehouseStock stock = stockRequest.stock();
            stock.setQuantity(zero(stock.getQuantity()).add(stockDelta(invoice.getDirection(), stockRequest.quantity())));
            if (invoice.getDirection() == InvoiceDirection.PURCHASE && invoice.getCustomer() != null) {
                stock.setValuationSupplierId(invoice.getCustomer().getId());
            }
        }

        for (int i = 0; i < preparedItems.size() && !cancelled; i++) {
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
        if (request == null) request = new RetailInvoiceRequestDTO();
        if (request.getInvoice() == null) request.setInvoice(new InvoiceDTO());
        if (request.getPayments() == null) request.setPayments(new ArrayList<>());
        InvoiceDTO savedInvoice = create(request.getInvoice());
        for (var payment : request.getPayments()) {
            if (payment == null) continue;
            transactionService.createRetailTransaction(savedInvoice.getId(), payment);
        }
        if (savedInvoice.getStatus() == InvoiceStatus.CANCELLED) return savedInvoice;
        return confirmInvoice(savedInvoice.getId());
    }

    @Transactional
    public InvoiceDTO updateInvoice(Long invoiceId, InvoiceDTO request) {
        Invoice invoice = findInvoiceForUpdate(invoiceId);
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled invoice cannot be edited");
        }
        if (request == null) request = convertToDTO(invoice);
        if (request.getItems() == null) request.setItems(new ArrayList<>());
        String invoiceNumber = request.getInvoiceNumber() == null
                ? invoice.getInvoiceNumber()
                : request.getInvoiceNumber().trim();
        if (request.getDirection() != null) invoice.setDirection(request.getDirection());
        if (request.getCustomerId() != null) {
            Long customerId = request.getCustomerId();
            invoice.setCustomer(customerRepository.findById(customerId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Customer not found: " + customerId)));
        }
        if (request.getType() != null) invoice.setType(request.getType());
        invoice.setUseCustomerPrices(invoice.getCustomer() != null
                && invoice.getCustomer().hasFixedPrices());

        List<InvoiceItem> existingItems =
                invoiceItemRepository.findByInvoiceId(invoiceId);
        List<PreparedItem> preparedItems = new ArrayList<>();
        List<StockRequest> stockRequests = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (InvoiceItemDTO itemDTO : request.getItems()) {
            if (itemDTO == null) continue;
            if (itemDTO.getWarehouseId() == null || itemDTO.getProductId() == null) {
                throw new BusinessRuleException("Each item needs a product and a warehouse");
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

            InvoiceItem values = invoiceItemService.convertToEntity(itemDTO);
            InvoiceItem item = existingItem == null ? values : existingItem;
            item.setInvoice(invoice);
            item.setProduct(values.getProduct());
            item.setProductName(values.getProductName());
            item.setQuantity(values.getQuantity());
            item.setDiscount(values.getDiscount());
            item.setNotes(values.getNotes());
            item.setActive(true);

            if (itemDTO.getReturnedQuantity() != null) {
                item.setReturnedQuantity(itemDTO.getReturnedQuantity());
            }
            BigDecimal unitPrice = itemDTO.getUnitPrice() == null
                    ? getUnitPrice(invoice, item.getProduct()) : itemDTO.getUnitPrice();
            BigDecimal itemDiscount = item.getDiscount() == null
                    ? BigDecimal.ZERO : item.getDiscount();
            BigDecimal gross = unitPrice.multiply(
                    item.getQuantity() == null ? BigDecimal.ZERO : item.getQuantity()
            );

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

        stockRequests.sort(
                Comparator.comparing(
                                (StockRequest stockRequest) ->
                                        stockRequest.key().warehouseId()
                        )
                        .thenComparing(stockRequest ->
                                stockRequest.key().productId())
        );
        // Judge the edit by its net stock difference per
        // warehouse/product (new effect minus the old invoice's net
        // movement effect) before reversing anything: re-saving the
        // same sale quantity or reducing it is never blocked, while
        // increasing the outgoing quantity beyond the current
        // availability is. This also covers direction changes and
        // removed lines (e.g. removing a purchase line deducts).
        validateInvoiceUpdateStock(invoice, existingItems, stockRequests);

        // Reverse the old invoice's net stock effect, preserving its movement history.
        reverseInvoiceMovements(invoice, existingItems);
        for (InvoiceItem existingItem : existingItems) {
            if (preparedItems.stream().noneMatch(prepared -> existingItem.getId().equals(prepared.item().getId()))) {
                if (invoice.getDirection() == InvoiceDirection.PURCHASE) clearPurchaseSupplier(invoice, List.of(existingItem));
                existingItem.setActive(false);
            }
        }

        BigDecimal discount = request.getDiscount() == null
                ? zero(invoice.getDiscount())
                : request.getDiscount();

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
            stock.setQuantity(zero(stock.getQuantity()).add(stockDelta(invoice.getDirection(), stockRequest.quantity())));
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
        List<Long> itemIds = items.stream().map(InvoiceItem::getId).toList();

        // Judge the return/waste reversals together with the invoice's
        // own stock reversal as one net amount per warehouse/product,
        // so deleting a sale whose returned goods were used elsewhere
        // is not blocked by a leg the sale reversal itself offsets.
        List<StockGuard.Leg> reversalLegs = new ArrayList<>(
                stockReturnWasteService.lockAndReverseStockLegsForInvoiceItems(itemIds));
        List<InvoiceStockNet> stockNets = invoice.getStatus() == InvoiceStatus.CANCELLED
                ? List.of() : invoiceStockNets(items);
        reversalLegs.addAll(reverseLegs(stockNets));
        validateNetStockDeductions(reversalLegs);

        stockReturnWasteService.deleteForInvoiceItemsWithPrevalidatedStock(itemIds);

        transactionService.deleteTransactionsForInvoice(invoiceId);
        receiptRepository.deleteAll(receiptRepository.findByInvoiceId(invoiceId));
        receiptRepository.flush();

        if (invoice.getStatus() != InvoiceStatus.CANCELLED) {
            applyInvoiceNetReversal(invoice, stockNets);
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
        Map<Long, List<InvoiceItem>> itemsByInvoice = new java.util.LinkedHashMap<>();
        for (Invoice invoice : customerInvoices) {
            itemsByInvoice.put(invoice.getId(),
                    invoiceItemRepository.findByInvoiceId(invoice.getId()));
        }
        List<Long> customerItemIds = itemsByInvoice.values().stream()
                .flatMap(List::stream).map(InvoiceItem::getId).toList();

        // One combined net check across every invoice reversal and
        // return/waste reversal, per warehouse/product, before deleting.
        List<StockGuard.Leg> reversalLegs = new ArrayList<>(
                stockReturnWasteService.lockAndReverseStockLegsForInvoiceItems(customerItemIds));
        Map<Long, List<InvoiceStockNet>> stockNetsByInvoice = new java.util.LinkedHashMap<>();
        for (Invoice invoice : customerInvoices) {
            if (invoice.getStatus() == InvoiceStatus.CANCELLED) continue;
            List<InvoiceStockNet> stockNets =
                    invoiceStockNets(itemsByInvoice.get(invoice.getId()));
            stockNetsByInvoice.put(invoice.getId(), stockNets);
            reversalLegs.addAll(reverseLegs(stockNets));
        }
        validateNetStockDeductions(reversalLegs);

        stockReturnWasteService.deleteForInvoiceItemsWithPrevalidatedStock(customerItemIds);
        for (Invoice invoice : customerInvoices) {
            List<InvoiceItem> items = itemsByInvoice.get(invoice.getId());
            if (invoice.getDirection() == InvoiceDirection.PURCHASE) clearPurchaseSupplier(invoice, items);

            // Cancelled invoices already returned their net stock when they were cancelled.
            if (invoice.getStatus() != InvoiceStatus.CANCELLED) {
                applyInvoiceNetReversal(invoice,
                        stockNetsByInvoice.getOrDefault(invoice.getId(), List.of()));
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
        if (itemDTO == null) {
            return convertToDTO(invoice);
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
                && requestedDiscount.compareTo(currentDiscount) == 0
                && (itemDTO.getUnitPrice() == null
                        || (replacement.getUnitPrice() != null
                                && itemDTO.getUnitPrice().compareTo(replacement.getUnitPrice()) == 0))
                && (itemDTO.getProductName() == null
                        || itemDTO.getProductName().equals(replacement.getProductName()))
                && (itemDTO.getReturnedQuantity() == null
                        || (replacement.getReturnedQuantity() != null
                                && itemDTO.getReturnedQuantity().compareTo(replacement.getReturnedQuantity()) == 0))) {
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
        boolean removed = request.getItems().removeIf(
                item -> itemId != null && itemId.equals(item.getId())
        );
        if (!removed) {
            throw new ResourceNotFoundException(
                    "Invoice item not found: " + itemId
            );
        }
        return updateInvoice(invoiceId, request);
    }

    public Invoice convertToEntity(InvoiceDTO dto) {
        InvoiceDTO values = dto == null ? new InvoiceDTO() : dto;
        InvoiceDirection direction = values.getDirection() == null
                ? InvoiceDirection.SALE : values.getDirection();
        Customer customer = null;
        if (values.getCustomerId() != null) {
            customer = customerRepository.findById(values.getCustomerId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Customer not found: " + values.getCustomerId()));
        }
        InvoiceType actualType = values.getType() != null ? values.getType()
                : customer != null && customer.getCategory() != null
                        ? InvoiceType.valueOf(customer.getCategory().name())
                        : InvoiceType.SMALL_WHOLESALE;
        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber(values.getInvoiceNumber() == null
                ? "" : values.getInvoiceNumber().trim());
        invoice.setCustomer(customer);
        invoice.setType(actualType);
        invoice.setDirection(direction);
        invoice.setUseCustomerPrices(customer != null && customer.hasFixedPrices());
        invoice.setStatus(values.getStatus() != null ? values.getStatus()
                : direction == InvoiceDirection.SALE && actualType != InvoiceType.SMALL_WHOLESALE
                        ? InvoiceStatus.DRAFT : InvoiceStatus.CONFIRMED);
        invoice.setCreatedAt(values.getCreatedAt() == null
                ? CairoTime.now() : values.getCreatedAt());
        invoice.setDiscount(values.getDiscount() == null
                ? BigDecimal.ZERO : values.getDiscount());
        invoice.setNotes(values.getNotes());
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

    /**
     * Net stock effect of an invoice's movements, summed per
     * warehouse/product across all of its lines.
     */
    private List<InvoiceStockNet> invoiceStockNets(List<InvoiceItem> items) {
        List<InvoiceStockNet> stockNets = new ArrayList<>();
        for (InvoiceItem item : items) {
            for (InventoryMovement movement :
                    movementRepository.findByInvoiceItemId(item.getId())) {
                InvoiceStockNet stockNet = findOrCreateStockNet(
                        stockNets,
                        movement.getWarehouse(),
                        movement.getProduct(),
                        movement.getInvoiceItem()
                );
                stockNet.add(movement.getType() == MovementType.OUT
                        ? zero(movement.getQuantity()).negate()
                        : zero(movement.getQuantity()));
            }
        }
        stockNets.sort(
                Comparator.comparing((InvoiceStockNet net) -> net.warehouse().getId())
                        .thenComparing(net -> net.product().getId())
        );
        return stockNets;
    }

    /** Signed legs that undo the given net stock effects. */
    private List<StockGuard.Leg> reverseLegs(List<InvoiceStockNet> stockNets) {
        return stockNets.stream()
                .map(net -> StockGuard.Leg.of(net.warehouse(), net.product(),
                        net.quantity().negate()))
                .toList();
    }

    /**
     * Reversal leg of an invoice edit. Availability was already judged
     * on the edit's combined net difference in
     * {@link #validateInvoiceUpdateStock}, so this leg alone (which may
     * deduct, e.g. reversing a purchase that is immediately re-applied)
     * is not checked again.
     */
    private void reverseInvoiceMovements(Invoice invoice, List<InvoiceItem> items) {
        for (InvoiceStockNet net : invoiceStockNets(items)) {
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

    /**
     * Cancellation reversal: returning a sale's stock is never blocked;
     * reversing a purchase deducts and must fit the available quantity.
     * All warehouse/product nets are validated before any is applied.
     */
    private void reverseInvoiceNetMovements(Invoice invoice, List<InvoiceItem> items) {
        List<InvoiceStockNet> stockNets = invoiceStockNets(items);
        validateNetStockDeductions(reverseLegs(stockNets));
        applyInvoiceNetReversal(invoice, stockNets);
    }

    /** Applies a reversal whose net deduction was already validated. */
    private void applyInvoiceNetReversal(Invoice invoice, List<InvoiceStockNet> stockNets) {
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
        BigDecimal delta = type == MovementType.OUT ? zero(quantity).negate() : zero(quantity);
        stock.setQuantity(zero(stock.getQuantity()).add(delta));
    }

    /**
     * Locks each warehouse/stock row in key order and rejects a net
     * deduction above the available quantity before anything is applied.
     * A missing stock row means zero available and is not created here.
     */
    private void validateNetStockDeductions(List<StockGuard.Leg> legs) {
        for (StockGuard.Leg leg : StockGuard.aggregate(legs)) {
            Warehouse lockedWarehouse = warehouseRepository.findByIdForUpdate(leg.warehouseId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Warehouse not found: " + leg.warehouseId()));
            WarehouseStock stock = warehouseStockRepository
                    .findByWarehouseIdAndProductIdForUpdate(leg.warehouseId(), leg.productId())
                    .orElse(null);
            StockGuard.Leg named = leg.withWarehouseName(lockedWarehouse.getName());
            if (named.productName() == null) {
                named = named.withProductName(productRepository.findById(leg.productId())
                        .map(Product::getName).orElse(null));
            }
            StockGuard.requireAvailable(named,
                    stock == null ? BigDecimal.ZERO : zero(stock.getQuantity()));
        }
    }

    /**
     * Create path: locks the aggregated stock rows and, for a sale that
     * will actually deduct, rejects an aggregated outgoing quantity
     * above the available quantity before the invoice is saved. Missing
     * stock rows are only created after every line has passed.
     */
    private void lockAndValidateStock(List<StockRequest> stockRequests,
                                      InvoiceDirection direction,
                                      boolean applyStock) {
        Map<StockKey, Warehouse> lockedWarehouses = new java.util.LinkedHashMap<>();
        Map<StockKey, WarehouseStock> lockedStocks = new java.util.LinkedHashMap<>();
        for (StockRequest request : stockRequests) {
            StockKey key = request.key();
            Warehouse lockedWarehouse = warehouseRepository.findByIdForUpdate(key.warehouseId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Warehouse not found: " + key.warehouseId()));
            WarehouseStock stock = warehouseStockRepository
                    .findByWarehouseIdAndProductIdForUpdate(key.warehouseId(), key.productId())
                    .orElse(null);
            if (applyStock) {
                // Signed delta: a sale with a negative/zero quantity adds
                // stock or changes nothing and is never rejected; a
                // purchase with a negative quantity deducts and is judged.
                StockGuard.requireAvailable(
                        new StockGuard.Leg(key.warehouseId(), lockedWarehouse.getName(),
                                key.productId(),
                                productRepository.findById(key.productId())
                                        .map(Product::getName).orElse(null),
                                stockDelta(direction, request.quantity())),
                        stock == null ? BigDecimal.ZERO : zero(stock.getQuantity()));
            }
            lockedWarehouses.put(key, lockedWarehouse);
            lockedStocks.put(key, stock);
        }
        for (StockRequest request : stockRequests) {
            StockKey key = request.key();
            WarehouseStock stock = lockedStocks.get(key);
            if (stock == null) {
                stock = new WarehouseStock();
                stock.setWarehouse(lockedWarehouses.get(key));
                stock.setProduct(productRepository.getReferenceById(key.productId()));
                stock.setQuantity(BigDecimal.ZERO);
                stock = warehouseStockRepository.save(stock);
            }
            request.setStock(stock);
        }
    }

    /**
     * Edit path: validates the combined net difference (reversal of the
     * old invoice plus the new lines) per warehouse/product and locks
     * the new lines' stock rows for the apply step that follows.
     */
    private void validateInvoiceUpdateStock(Invoice invoice,
                                            List<InvoiceItem> existingItems,
                                            List<StockRequest> stockRequests) {
        List<StockGuard.Leg> legs = new ArrayList<>(
                reverseLegs(invoiceStockNets(existingItems)));
        for (StockRequest request : stockRequests) {
            legs.add(new StockGuard.Leg(
                    request.key().warehouseId(), null,
                    request.key().productId(), null,
                    stockDelta(invoice.getDirection(), request.quantity())));
        }
        validateNetStockDeductions(legs);
        for (StockRequest request : stockRequests) {
            request.setStock(findStockForUpdate(
                    request.key().warehouseId(), request.key().productId()));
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
                .orElseGet(() -> {
                    WarehouseStock stock = new WarehouseStock();
                    stock.setWarehouse(warehouseRepository.findById(warehouseId)
                            .orElseThrow(() -> new ResourceNotFoundException(
                                    "Warehouse not found: " + warehouseId)));
                    stock.setProduct(productRepository.findById(productId)
                            .orElseThrow(() -> new ResourceNotFoundException(
                                    "Product not found: " + productId)));
                    stock.setQuantity(BigDecimal.ZERO);
                    return warehouseStockRepository.save(stock);
                });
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
