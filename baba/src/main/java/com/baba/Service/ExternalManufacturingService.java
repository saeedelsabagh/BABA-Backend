package com.baba.Service;

import com.baba.dto.ExternalManufacturingLineDTO;
import com.baba.dto.ExternalManufacturingOrderDTO;
import com.baba.dto.PagedResponse;
import com.baba.entity.*;
import com.baba.enums.ExternalManufacturingStatus;
import com.baba.enums.MovementType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class ExternalManufacturingService {
    private final ExternalManufacturingOrderRepository orderRepository;
    private final WarehouseRepository warehouseRepository;
    private final ProductRepository productRepository;
    private final WarehouseStockRepository stockRepository;
    private final InventoryMovementRepository movementRepository;

    public ExternalManufacturingService(ExternalManufacturingOrderRepository orderRepository,
                                        WarehouseRepository warehouseRepository,
                                        ProductRepository productRepository,
                                        WarehouseStockRepository stockRepository,
                                        InventoryMovementRepository movementRepository) {
        this.orderRepository = orderRepository;
        this.warehouseRepository = warehouseRepository;
        this.productRepository = productRepository;
        this.stockRepository = stockRepository;
        this.movementRepository = movementRepository;
    }

    @Transactional(readOnly = true)
    public List<ExternalManufacturingOrderDTO> getAll() {
        return orderRepository.findAllByOrderByOrderDateDescIdDesc().stream().map(this::toDTO).toList();
    }

    @Transactional(readOnly = true)
    public PagedResponse<ExternalManufacturingOrderDTO> getPage(String keyword, String factory,
                                                                ExternalManufacturingStatus status,
                                                                LocalDate fromDate, LocalDate toDate,
                                                                int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        String factoryFilter = factory == null || factory.isBlank() ? null : factory;
        // Page the order ids in the database first, then load only those
        // orders (with their embedded materials/products/returns) so the
        // collections cannot duplicate rows or break the page boundaries.
        Page<Long> idPage = orderRepository.searchPageIds(
                keyword == null ? "" : keyword.trim(), factoryFilter, status, fromDate, toDate,
                PageRequest.of(safePage, safeSize,
                        Sort.by(Sort.Direction.DESC, "orderDate").and(Sort.by(Sort.Direction.DESC, "id"))));
        Map<Long, ExternalManufacturingOrder> byId = idPage.isEmpty() ? Map.of()
                : orderRepository.findByIdIn(idPage.getContent()).stream()
                        .collect(Collectors.toMap(ExternalManufacturingOrder::getId, Function.identity()));
        List<ExternalManufacturingOrderDTO> content = idPage.getContent().stream()
                .map(byId::get).filter(Objects::nonNull).map(this::toDTO).toList();
        return PagedResponse.from(new PageImpl<>(content, idPage.getPageable(), idPage.getTotalElements()));
    }

    @Transactional(readOnly = true)
    public List<String> getFactories() {
        return orderRepository.findDistinctFactories();
    }

    @Transactional(readOnly = true)
    public ExternalManufacturingOrderDTO getById(Long id) {
        return toDTO(findOrder(id));
    }

    public ExternalManufacturingOrderDTO create(ExternalManufacturingOrderDTO dto) {
        if (dto == null) dto = new ExternalManufacturingOrderDTO();
        validate(dto);
        ExternalManufacturingOrder order = new ExternalManufacturingOrder();
        order.setOrderNumber("PENDING-" + UUID.randomUUID().toString().substring(0, 20));
        applyHeader(order, dto);
        replaceLines(order, dto);
        orderRepository.saveAndFlush(order);
        order.setOrderNumber(String.format("MO-%d-%03d", order.getOrderDate().getYear(), order.getId()));
        // Materials dispatched, materials returned and products received
        // are summed per warehouse/product first: only the net outgoing
        // quantity must fit the available quantity.
        List<StockLeg> legs = appliedStockLegs(order);
        validateNetStockDeductions(legs);
        applyStockLegs(legs);
        return toDTO(orderRepository.save(order));
    }

    public ExternalManufacturingOrderDTO update(Long id, ExternalManufacturingOrderDTO dto) {
        if (dto == null) dto = new ExternalManufacturingOrderDTO();
        validate(dto);
        ExternalManufacturingOrder order = findOrderForUpdate(id);
        if (order.getStatus() == ExternalManufacturingStatus.CANCELLED)
            throw new BusinessRuleException("أعد تفعيل أمر التصنيع قبل تعديله.");
        // Capture the old stock effect, build the new one, and judge only
        // the combined net difference per warehouse/product before any
        // stock changes: re-saving the same dispatched quantity is never
        // blocked, increasing it beyond availability is.
        List<StockLeg> reverseLegs = reverseStockLegs(order,
                "تعديل أمر التصنيع " + order.getOrderNumber());
        applyHeader(order, dto);
        replaceLines(order, dto);
        List<StockLeg> newLegs = appliedStockLegs(order);
        List<StockLeg> combined = new ArrayList<>(reverseLegs);
        combined.addAll(newLegs);
        validateNetStockDeductions(combined);
        applyStockLegs(reverseLegs);
        applyStockLegs(newLegs);
        return toDTO(orderRepository.save(order));
    }

    public void updateStatus(Long id, ExternalManufacturingStatus status) {
        ExternalManufacturingOrder order = findOrderForUpdate(id);
        if (status == null) return;
        boolean wasCancelled = order.getStatus() == ExternalManufacturingStatus.CANCELLED;
        boolean nowCancelled = status == ExternalManufacturingStatus.CANCELLED;
        if (wasCancelled != nowCancelled) {
            // Cancelling returns outstanding materials but deducts the
            // received products; reactivating does the opposite. Both
            // directions are judged by their net effect per
            // warehouse/product before anything is applied, so a leg
            // offset by the other is not blocked on its own.
            List<StockLeg> legs = new ArrayList<>();
            if (nowCancelled) {
                String memo = "إلغاء أمر التصنيع " + order.getOrderNumber();
                legs.addAll(reverseReceivedProductLegs(order, memo));
                legs.addAll(outstandingMaterialLegs(order, memo, true));
            } else {
                String memo = "إعادة تفعيل أمر التصنيع " + order.getOrderNumber();
                legs.addAll(outstandingMaterialLegs(order, memo, false));
                if (movementRepository.existsByNotesStartingWith(
                        "إلغاء أمر التصنيع " + order.getOrderNumber() + " - عكس استلام منتج"))
                    legs.addAll(restoreReceivedProductLegs(order, memo));
            }
            validateNetStockDeductions(legs);
            applyStockLegs(legs);
        }
        order.setStatus(status);
    }

    public void delete(Long id) {
        ExternalManufacturingOrder order = findOrderForUpdate(id);
        if (order.getStatus() == ExternalManufacturingStatus.CANCELLED)
            throw new BusinessRuleException("أعد تفعيل أمر التصنيع قبل حذفه.");
        List<StockLeg> reverseLegs = reverseStockLegs(order,
                "حذف أمر التصنيع " + order.getOrderNumber());
        validateNetStockDeductions(reverseLegs);
        applyStockLegs(reverseLegs);
        orderRepository.delete(order);
    }

    public ExternalManufacturingOrderDTO convertToDTO(ExternalManufacturingOrder order) { return toDTO(order); }

    private ExternalManufacturingOrder findOrder(Long id) {
        return orderRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("أمر التصنيع غير موجود: " + id));
    }

    private ExternalManufacturingOrder findOrderForUpdate(Long id) {
        return orderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("أمر التصنيع غير موجود: " + id));
    }

    private void validate(ExternalManufacturingOrderDTO dto) {
        for (ExternalManufacturingLineDTO line : safe(dto.getMaterials())) {
            if (line == null || line.getProductId() == null
                    || (line.getWarehouseId() == null && dto.getSourceWarehouseId() == null
                            && dto.getReceivingWarehouseId() == null))
                throw new BusinessRuleException("اختر صنفًا ومخزنًا لكل صف");
        }
        for (ExternalManufacturingLineDTO line : safe(dto.getProducts())) {
            if (line == null || line.getProductId() == null
                    || (line.getWarehouseId() == null && dto.getReceivingWarehouseId() == null
                            && dto.getSourceWarehouseId() == null))
                throw new BusinessRuleException("اختر صنفًا ومخزنًا لكل صف");
        }
        for (ExternalManufacturingLineDTO line : safe(dto.getReturns())) {
            if (line == null || line.getProductId() == null
                    || (line.getWarehouseId() == null && dto.getSourceWarehouseId() == null
                            && dto.getReceivingWarehouseId() == null))
                throw new BusinessRuleException("اختر صنفًا ومخزنًا لكل صف");
        }
        if (safe(dto.getMaterials()).isEmpty() && safe(dto.getProducts()).isEmpty()
                && safe(dto.getReturns()).isEmpty()
                && dto.getSourceWarehouseId() == null && dto.getReceivingWarehouseId() == null)
            throw new BusinessRuleException("اختر مخزنًا لأمر التصنيع");
    }

    private void applyHeader(ExternalManufacturingOrder order, ExternalManufacturingOrderDTO dto) {
        order.setManufacturer(dto.getManufacturer() == null ? "" : dto.getManufacturer().trim());
        Long sourceId = dto.getSourceWarehouseId();
        if (sourceId == null && !safe(dto.getMaterials()).isEmpty())
            sourceId = dto.getMaterials().get(0).getWarehouseId();
        if (sourceId == null && !safe(dto.getReturns()).isEmpty())
            sourceId = dto.getReturns().get(0).getWarehouseId();
        Long receivingId = dto.getReceivingWarehouseId();
        if (receivingId == null && !safe(dto.getProducts()).isEmpty())
            receivingId = dto.getProducts().get(0).getWarehouseId();
        if (sourceId == null) sourceId = receivingId;
        if (receivingId == null) receivingId = sourceId;
        order.setSourceWarehouse(warehouse(sourceId));
        order.setReceivingWarehouse(warehouse(receivingId));
        order.setOrderDate(dto.getOrderDate() == null ? LocalDate.now() : dto.getOrderDate());
        order.setExpectedDeliveryDate(dto.getExpectedDeliveryDate());
        order.setStatus(dto.getStatus() == null
                ? (order.getStatus() == null ? ExternalManufacturingStatus.IN_PROGRESS : order.getStatus())
                : dto.getStatus());
        order.setWastageQuantity(dto.getWastageQuantity() == null ? BigDecimal.ZERO : dto.getWastageQuantity());
        order.setNotes(dto.getNotes());
    }

    private void replaceLines(ExternalManufacturingOrder order, ExternalManufacturingOrderDTO dto) {
        order.getMaterials().clear(); order.getProducts().clear(); order.getReturns().clear();
        for (ExternalManufacturingLineDTO line : safe(dto.getMaterials())) {
            ExternalManufacturingMaterial row = new ExternalManufacturingMaterial();
            row.setOrder(order); row.setProduct(product(line.getProductId()));
            row.setWarehouse(warehouse(line.getWarehouseId() == null ? order.getSourceWarehouse().getId() : line.getWarehouseId()));
            row.setQuantitySent(zero(line.getQuantity())); row.setNotes(line.getNotes());
            order.getMaterials().add(row);
        }
        for (ExternalManufacturingLineDTO line : safe(dto.getProducts())) {
            ExternalManufacturingProduct row = new ExternalManufacturingProduct();
            row.setOrder(order); row.setProduct(product(line.getProductId()));
            row.setWarehouse(warehouse(line.getWarehouseId() == null ? order.getReceivingWarehouse().getId() : line.getWarehouseId()));
            row.setReceivedQuantity(zero(line.getReceivedQuantity()));
            row.setExpectedQuantity(line.getExpectedQuantity() == null ? zero(line.getReceivedQuantity()) : line.getExpectedQuantity());
            row.setNotes(line.getNotes()); order.getProducts().add(row);
        }
        for (ExternalManufacturingLineDTO line : safe(dto.getReturns())) {
            ExternalManufacturingReturn row = new ExternalManufacturingReturn();
            row.setOrder(order); row.setProduct(product(line.getProductId()));
            row.setWarehouse(warehouse(line.getWarehouseId() == null ? order.getSourceWarehouse().getId() : line.getWarehouseId()));
            row.setQuantity(zero(line.getQuantity()));
            row.setReturnDate(parseDateOrToday(line.getDate()));
            row.setNotes(line.getNotes()); order.getReturns().add(row);
        }
    }

    private Product product(Long id) { return productRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("الصنف غير موجود: " + id)); }
    private Warehouse warehouse(Long id) { return warehouseRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("المخزن غير موجود: " + id)); }
    private String stockKey(Long warehouseId, Long productId) { return warehouseId + ":" + productId; }

    /** One signed stock effect of an order, with its movement memo. */
    private record StockLeg(Warehouse warehouse, Product product,
                            BigDecimal delta, String memo, boolean record) {
        StockGuard.Leg guardLeg() {
            return StockGuard.Leg.of(warehouse, product, delta);
        }
    }

    /** Stock effect of the order as it currently stands. */
    private List<StockLeg> appliedStockLegs(ExternalManufacturingOrder order) {
        String memo = "أمر تصنيع " + order.getOrderNumber();
        List<StockLeg> legs = new ArrayList<>();
        if (order.getStatus() != ExternalManufacturingStatus.CANCELLED) {
            for (ExternalManufacturingMaterial material : order.getMaterials())
                legs.add(new StockLeg(material.getWarehouse(), material.getProduct(),
                        zero(material.getQuantitySent()).negate(), memo + " - صرف خامة", true));
            for (ExternalManufacturingReturn returned : order.getReturns())
                legs.add(new StockLeg(returned.getWarehouse(), returned.getProduct(),
                        zero(returned.getQuantity()), memo + " - مرتجع خامة", true));
        }
        for (ExternalManufacturingProduct output : order.getProducts())
            if (zero(output.getReceivedQuantity()).compareTo(BigDecimal.ZERO) != 0)
                legs.add(new StockLeg(output.getWarehouse(), output.getProduct(),
                        output.getReceivedQuantity(), memo + " - استلام منتج", true));
        return legs;
    }

    /** Exact reversal of {@link #appliedStockLegs} for edit/delete. */
    private List<StockLeg> reverseStockLegs(ExternalManufacturingOrder order, String memo) {
        List<StockLeg> legs = new ArrayList<>();
        if (order.getStatus() != ExternalManufacturingStatus.CANCELLED) {
            for (ExternalManufacturingMaterial material : order.getMaterials())
                legs.add(new StockLeg(material.getWarehouse(), material.getProduct(),
                        zero(material.getQuantitySent()), memo + " - عكس صرف خامة", true));
            for (ExternalManufacturingReturn returned : order.getReturns())
                legs.add(new StockLeg(returned.getWarehouse(), returned.getProduct(),
                        zero(returned.getQuantity()).negate(), memo + " - عكس مرتجع خامة", true));
        }
        for (ExternalManufacturingProduct output : order.getProducts())
            if (zero(output.getReceivedQuantity()).compareTo(BigDecimal.ZERO) != 0)
                legs.add(new StockLeg(output.getWarehouse(), output.getProduct(),
                        output.getReceivedQuantity().negate(), memo + " - عكس استلام منتج", true));
        return legs;
    }

    /**
     * Outstanding materials (sent minus returned) for cancel/reactivate.
     * {@code restore} returns them to stock; otherwise they are
     * dispatched again. Per-material amounts match the historical
     * behaviour, including duplicate material lines.
     */
    private List<StockLeg> outstandingMaterialLegs(
            ExternalManufacturingOrder order, String memo, boolean restore) {
        Map<String, BigDecimal> returned = order.getReturns().stream().collect(Collectors.groupingBy(r -> stockKey(r.getWarehouse().getId(), r.getProduct().getId()), Collectors.reducing(BigDecimal.ZERO, ExternalManufacturingReturn::getQuantity, BigDecimal::add)));
        List<StockLeg> legs = new ArrayList<>();
        for (ExternalManufacturingMaterial material : order.getMaterials()) {
            BigDecimal outstanding = zero(material.getQuantitySent()).subtract(returned.getOrDefault(stockKey(material.getWarehouse().getId(), material.getProduct().getId()), BigDecimal.ZERO));
            if (outstanding.compareTo(BigDecimal.ZERO) != 0)
                legs.add(new StockLeg(material.getWarehouse(), material.getProduct(),
                        restore ? outstanding : outstanding.negate(), memo, true));
        }
        return legs;
    }

    private List<StockLeg> reverseReceivedProductLegs(ExternalManufacturingOrder order, String memo) {
        List<StockLeg> legs = new ArrayList<>();
        for (ExternalManufacturingProduct output : order.getProducts()) {
            if (zero(output.getReceivedQuantity()).compareTo(BigDecimal.ZERO) == 0) continue;
            legs.add(new StockLeg(output.getWarehouse(), output.getProduct(),
                    output.getReceivedQuantity().negate(), memo + " - عكس استلام منتج", true));
        }
        return legs;
    }

    private List<StockLeg> restoreReceivedProductLegs(ExternalManufacturingOrder order, String memo) {
        List<StockLeg> legs = new ArrayList<>();
        for (ExternalManufacturingProduct output : order.getProducts())
            if (zero(output.getReceivedQuantity()).compareTo(BigDecimal.ZERO) != 0)
                legs.add(new StockLeg(output.getWarehouse(), output.getProduct(),
                        output.getReceivedQuantity(), memo + " - إعادة استلام منتج", true));
        return legs;
    }

    /**
     * Locks each warehouse/stock row in key order and rejects a net
     * deduction above the available quantity before anything is applied.
     * A missing stock row means zero available and is not created here.
     */
    private void validateNetStockDeductions(List<StockLeg> legs) {
        for (StockGuard.Leg leg : StockGuard.aggregate(
                legs.stream().map(StockLeg::guardLeg).toList())) {
            Warehouse lockedWarehouse = warehouseRepository.findByIdForUpdate(leg.warehouseId())
                    .orElseThrow(() -> new ResourceNotFoundException("المخزن غير موجود: " + leg.warehouseId()));
            WarehouseStock stock = stockRepository
                    .findByWarehouseIdAndProductIdForUpdate(leg.warehouseId(), leg.productId())
                    .orElse(null);
            StockGuard.requireAvailable(
                    leg.withWarehouseName(lockedWarehouse.getName()),
                    stock == null ? BigDecimal.ZERO : zero(stock.getQuantity()));
        }
    }

    private void applyStockLegs(List<StockLeg> legs) {
        for (StockLeg leg : legs)
            changeStock(leg.warehouse(), leg.product(), leg.delta(), leg.memo(), leg.record());
    }

    // Applies one already-validated leg; availability is judged on the
    // aggregated net effect in validateNetStockDeductions, not per leg.
    private void changeStock(Warehouse warehouse, Product product, BigDecimal delta, String memo) { changeStock(warehouse, product, delta, memo, true); }
    private void changeStock(Warehouse warehouse, Product product, BigDecimal delta, String memo, boolean record) {
        if (delta.compareTo(BigDecimal.ZERO) == 0) return;
        warehouseRepository.findByIdForUpdate(warehouse.getId())
                .orElseThrow(() -> new ResourceNotFoundException("المخزن غير موجود: " + warehouse.getId()));
        WarehouseStock stock = stockRepository.findByWarehouseIdAndProductIdForUpdate(warehouse.getId(), product.getId()).orElse(null);
        if (stock == null) {
            stock = new WarehouseStock(); stock.setWarehouse(warehouse); stock.setProduct(product); stock.setQuantity(BigDecimal.ZERO);
        }
        stock.setQuantity(zero(stock.getQuantity()).add(delta)); stockRepository.save(stock);
        if (record) {
            InventoryMovement movement = new InventoryMovement(); movement.setWarehouse(warehouse); movement.setProduct(product);
            movement.setType(delta.compareTo(BigDecimal.ZERO) > 0 ? MovementType.IN : MovementType.OUT); movement.setQuantity(delta.abs());
            movement.setCreatedAt(LocalDateTime.now()); movement.setNotes(memo); movementRepository.save(movement);
        }
    }

    private ExternalManufacturingOrderDTO toDTO(ExternalManufacturingOrder order) {
        ExternalManufacturingOrderDTO dto = new ExternalManufacturingOrderDTO();
        dto.setId(order.getId()); dto.setOrderNumber(order.getOrderNumber()); dto.setManufacturer(order.getManufacturer());
        dto.setSourceWarehouseId(order.getSourceWarehouse().getId());
        dto.setSourceWarehouseName(order.getMaterials().stream().map(m -> m.getWarehouse().getName()).distinct().collect(Collectors.joining("، ")));
        dto.setReceivingWarehouseId(order.getReceivingWarehouse().getId());
        dto.setReceivingWarehouseName(order.getProducts().stream().map(p -> p.getWarehouse().getName()).distinct().collect(Collectors.joining("، ")));
        dto.setOrderDate(order.getOrderDate()); dto.setExpectedDeliveryDate(order.getExpectedDeliveryDate()); dto.setStatus(order.getStatus());
        dto.setWastageQuantity(order.getWastageQuantity()); dto.setNotes(order.getNotes());
        Map<String, BigDecimal> returned = order.getReturns().stream().collect(Collectors.groupingBy(r -> stockKey(r.getWarehouse().getId(), r.getProduct().getId()), Collectors.reducing(BigDecimal.ZERO, ExternalManufacturingReturn::getQuantity, BigDecimal::add)));
        dto.setMaterials(order.getMaterials().stream().map(m -> {
            ExternalManufacturingLineDTO line = base(m.getProduct(), m.getWarehouse(), m.getId(), m.getNotes()); line.setQuantity(m.getQuantitySent());
            line.setRemainingQuantity(order.getStatus() == ExternalManufacturingStatus.CANCELLED
                    ? BigDecimal.ZERO : m.getQuantitySent().subtract(returned.getOrDefault(stockKey(m.getWarehouse().getId(), m.getProduct().getId()), BigDecimal.ZERO))); return line;
        }).toList());
        dto.setProducts(order.getProducts().stream().map(p -> {
            ExternalManufacturingLineDTO line = base(p.getProduct(), p.getWarehouse(), p.getId(), p.getNotes()); line.setExpectedQuantity(p.getExpectedQuantity()); line.setReceivedQuantity(p.getReceivedQuantity()); return line;
        }).toList());
        dto.setReturns(order.getReturns().stream().map(r -> {
            ExternalManufacturingLineDTO line = base(r.getProduct(), r.getWarehouse(), r.getId(), r.getNotes()); line.setQuantity(r.getQuantity()); line.setDate(r.getReturnDate().toString()); return line;
        }).toList());
        return dto;
    }

    private ExternalManufacturingLineDTO base(Product product, Warehouse warehouse, Long id, String notes) {
        ExternalManufacturingLineDTO line = new ExternalManufacturingLineDTO(); line.setId(id); line.setProductId(product.getId());
        line.setProductName(product.getName()); line.setUnit(product.getUnit()); line.setWarehouseId(warehouse.getId()); line.setWarehouseName(warehouse.getName()); line.setNotes(notes); return line;
    }
    private <T> List<T> safe(List<T> items) { return items == null ? List.of() : items; }
    private static BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private static LocalDate parseDateOrToday(String value) {
        if (value == null || value.isBlank()) return LocalDate.now();
        try { return LocalDate.parse(value.trim()); } catch (RuntimeException e) { return LocalDate.now(); }
    }
}
