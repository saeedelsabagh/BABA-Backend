package com.baba.Service;

import com.baba.dto.ExternalManufacturingLineDTO;
import com.baba.dto.ExternalManufacturingOrderDTO;
import com.baba.entity.*;
import com.baba.enums.ExternalManufacturingStatus;
import com.baba.enums.MovementType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.InsufficientStockException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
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
    public ExternalManufacturingOrderDTO getById(Long id) {
        return toDTO(findOrder(id));
    }

    public ExternalManufacturingOrderDTO create(ExternalManufacturingOrderDTO dto) {
        validate(dto);
        ExternalManufacturingOrder order = new ExternalManufacturingOrder();
        order.setOrderNumber("PENDING-" + UUID.randomUUID().toString().substring(0, 20));
        applyHeader(order, dto);
        replaceLines(order, dto);
        orderRepository.saveAndFlush(order);
        order.setOrderNumber(String.format("MO-%d-%03d", order.getOrderDate().getYear(), order.getId()));
        applyStock(order, true);
        return toDTO(orderRepository.save(order));
    }

    public ExternalManufacturingOrderDTO update(Long id, ExternalManufacturingOrderDTO dto) {
        validate(dto);
        ExternalManufacturingOrder order = findOrderForUpdate(id);
        if (order.getStatus() == ExternalManufacturingStatus.CANCELLED)
            throw new BusinessRuleException("أعد تفعيل أمر التصنيع قبل تعديله.");
        reverseStock(order, "تعديل أمر التصنيع " + order.getOrderNumber());
        applyHeader(order, dto);
        replaceLines(order, dto);
        applyStock(order, true);
        return toDTO(orderRepository.save(order));
    }

    public void updateStatus(Long id, ExternalManufacturingStatus status) {
        if (status == null) throw new BusinessRuleException("حالة أمر التصنيع مطلوبة");
        ExternalManufacturingOrder order = findOrderForUpdate(id);
        boolean wasCancelled = order.getStatus() == ExternalManufacturingStatus.CANCELLED;
        boolean nowCancelled = status == ExternalManufacturingStatus.CANCELLED;
        if (wasCancelled != nowCancelled) {
            if (nowCancelled) {
                reverseReceivedProducts(order, "إلغاء أمر التصنيع " + order.getOrderNumber());
                restoreOutstandingMaterials(order, "إلغاء أمر التصنيع " + order.getOrderNumber());
            } else {
                dispatchOutstandingMaterials(order, "إعادة تفعيل أمر التصنيع " + order.getOrderNumber());
                if (movementRepository.existsByNotesStartingWith(
                        "إلغاء أمر التصنيع " + order.getOrderNumber() + " - عكس استلام منتج"))
                    restoreReceivedProducts(order, "إعادة تفعيل أمر التصنيع " + order.getOrderNumber());
            }
        }
        order.setStatus(status);
    }

    public void delete(Long id) {
        ExternalManufacturingOrder order = findOrderForUpdate(id);
        if (order.getStatus() == ExternalManufacturingStatus.CANCELLED)
            throw new BusinessRuleException("أعد تفعيل أمر التصنيع قبل حذفه.");
        reverseStock(order, "حذف أمر التصنيع " + order.getOrderNumber());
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
        if (dto == null || dto.getManufacturer() == null || dto.getManufacturer().isBlank()) {
            throw new BusinessRuleException("اسم المصنع حقل مطلوب");
        }
        if (dto.getWastageQuantity() != null && dto.getWastageQuantity().compareTo(BigDecimal.ZERO) < 0)
            throw new BusinessRuleException("كمية الهالك لا يمكن أن تكون سالبة");
        if (dto.getMaterials() == null || dto.getMaterials().isEmpty())
            throw new BusinessRuleException("أضف خامة واحدة على الأقل لأمر التصنيع");
        validateLines(dto.getMaterials(), true);
        validateLines(dto.getProducts(), false);
        Map<String, BigDecimal> sent = new HashMap<>();
        for (ExternalManufacturingLineDTO line : dto.getMaterials()) {
            Long warehouseId = line.getWarehouseId() == null ? dto.getSourceWarehouseId() : line.getWarehouseId();
            if (warehouseId == null) throw new BusinessRuleException("اختر مخزن خروج لكل خامة");
            sent.merge(stockKey(warehouseId, line.getProductId()), line.getQuantity(), BigDecimal::add);
        }
        Map<String, BigDecimal> returned = new HashMap<>();
        for (ExternalManufacturingLineDTO line : safe(dto.getReturns())) {
            if (line.getProductId() == null)
                throw new BusinessRuleException("المواد المرتجعة يجب أن تكون من خامات الأمر");
            positive(line.getQuantity(), "كمية المرتجع");
            Long warehouseId = line.getWarehouseId() == null ? dto.getSourceWarehouseId() : line.getWarehouseId();
            if (warehouseId == null) throw new BusinessRuleException("اختر مخزن دخول لكل خامة مرتجعة");
            returned.merge(stockKey(warehouseId, line.getProductId()), line.getQuantity(), BigDecimal::add);
        }
        returned.forEach((key, quantity) -> {
            if (quantity.compareTo(sent.getOrDefault(key, BigDecimal.ZERO)) > 0) throw new BusinessRuleException("كمية المرتجع أكبر من الكمية المرسلة من نفس المخزن");
        });
    }

    private void validateLines(List<ExternalManufacturingLineDTO> lines, boolean material) {
        Set<String> seen = new HashSet<>();
        for (ExternalManufacturingLineDTO line : safe(lines)) {
            if (line.getProductId() == null) throw new BusinessRuleException("اختر صنفًا لكل صف");
            if (material) {
                positive(line.getQuantity(), "الكمية المرسلة");
            } else if (line.getReceivedQuantity() == null || line.getReceivedQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessRuleException("سجل كمية المنتج التي وصلت فعليًا للمخزن");
            }
            if (material && line.getWarehouseId() == null)
                throw new BusinessRuleException("اختر مخزن خروج لكل خامة");
            if (!material && line.getWarehouseId() == null)
                throw new BusinessRuleException("اختر مخزن دخول لكل منتج ناتج");
            if (!seen.add(stockKey(line.getWarehouseId(), line.getProductId())))
                throw new BusinessRuleException("لا تكرر نفس الصنف من نفس المخزن في الجدول");
        }
    }

    private void positive(BigDecimal value, String label) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) throw new BusinessRuleException(label + " يجب أن تكون أكبر من صفر");
    }

    private void applyHeader(ExternalManufacturingOrder order, ExternalManufacturingOrderDTO dto) {
        order.setManufacturer(dto.getManufacturer().trim());
        Long sourceId = dto.getMaterials().get(0).getWarehouseId();
        if (sourceId == null) sourceId = dto.getSourceWarehouseId();
        Long receivingId = safe(dto.getProducts()).isEmpty() ? sourceId : dto.getProducts().get(0).getWarehouseId();
        if (receivingId == null) receivingId = dto.getReceivingWarehouseId();
        order.setSourceWarehouse(warehouseRepository.findById(sourceId).orElseThrow(() -> new ResourceNotFoundException("مخزن خروج الخامة غير موجود")));
        order.setReceivingWarehouse(warehouseRepository.findById(receivingId).orElseThrow(() -> new ResourceNotFoundException("مخزن دخول المنتج غير موجود")));
        order.setOrderDate(dto.getOrderDate() == null ? LocalDate.now() : dto.getOrderDate());
        order.setExpectedDeliveryDate(dto.getExpectedDeliveryDate());
        order.setStatus(dto.getStatus() == null ? ExternalManufacturingStatus.IN_PROGRESS : dto.getStatus());
        order.setWastageQuantity(dto.getWastageQuantity() == null ? BigDecimal.ZERO : dto.getWastageQuantity());
        order.setNotes(dto.getNotes());
    }

    private void replaceLines(ExternalManufacturingOrder order, ExternalManufacturingOrderDTO dto) {
        order.getMaterials().clear(); order.getProducts().clear(); order.getReturns().clear();
        for (ExternalManufacturingLineDTO line : safe(dto.getMaterials())) {
            ExternalManufacturingMaterial row = new ExternalManufacturingMaterial();
            row.setOrder(order); row.setProduct(product(line.getProductId()));
            row.setWarehouse(warehouse(line.getWarehouseId() == null ? dto.getSourceWarehouseId() : line.getWarehouseId()));
            row.setQuantitySent(line.getQuantity()); row.setNotes(line.getNotes());
            order.getMaterials().add(row);
        }
        for (ExternalManufacturingLineDTO line : safe(dto.getProducts())) {
            ExternalManufacturingProduct row = new ExternalManufacturingProduct();
            row.setOrder(order); row.setProduct(product(line.getProductId()));
            row.setWarehouse(warehouse(line.getWarehouseId() == null ? dto.getReceivingWarehouseId() : line.getWarehouseId()));
            row.setReceivedQuantity(line.getReceivedQuantity());
            row.setExpectedQuantity(line.getReceivedQuantity());
            row.setNotes(line.getNotes()); order.getProducts().add(row);
        }
        for (ExternalManufacturingLineDTO line : safe(dto.getReturns())) {
            ExternalManufacturingReturn row = new ExternalManufacturingReturn();
            row.setOrder(order); row.setProduct(product(line.getProductId()));
            row.setWarehouse(warehouse(line.getWarehouseId() == null ? dto.getSourceWarehouseId() : line.getWarehouseId()));
            row.setQuantity(line.getQuantity());
            row.setReturnDate(line.getDate() == null || line.getDate().isBlank() ? LocalDate.now() : LocalDate.parse(line.getDate()));
            row.setNotes(line.getNotes()); order.getReturns().add(row);
        }
    }

    private Product product(Long id) { return productRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("الصنف غير موجود: " + id)); }
    private Warehouse warehouse(Long id) { return warehouseRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("المخزن غير موجود: " + id)); }
    private String stockKey(Long warehouseId, Long productId) { return warehouseId + ":" + productId; }

    private void applyStock(ExternalManufacturingOrder order, boolean recordMovements) {
        String memo = "أمر تصنيع " + order.getOrderNumber();
        if (order.getStatus() != ExternalManufacturingStatus.CANCELLED) {
            for (ExternalManufacturingMaterial material : order.getMaterials()) changeStock(material.getWarehouse(), material.getProduct(), material.getQuantitySent().negate(), memo + " - صرف خامة");
            for (ExternalManufacturingReturn returned : order.getReturns()) changeStock(returned.getWarehouse(), returned.getProduct(), returned.getQuantity(), memo + " - مرتجع خامة");
        }
        for (ExternalManufacturingProduct output : order.getProducts())
            if (output.getReceivedQuantity().compareTo(BigDecimal.ZERO) > 0) changeStock(output.getWarehouse(), output.getProduct(), output.getReceivedQuantity(), memo + " - استلام منتج", recordMovements);
    }

    private void reverseStock(ExternalManufacturingOrder order, String memo) {
        if (order.getStatus() != ExternalManufacturingStatus.CANCELLED) {
            for (ExternalManufacturingMaterial material : order.getMaterials()) changeStock(material.getWarehouse(), material.getProduct(), material.getQuantitySent(), memo + " - عكس صرف خامة");
            for (ExternalManufacturingReturn returned : order.getReturns()) changeStock(returned.getWarehouse(), returned.getProduct(), returned.getQuantity().negate(), memo + " - عكس مرتجع خامة");
        }
        for (ExternalManufacturingProduct output : order.getProducts())
            if (output.getReceivedQuantity().compareTo(BigDecimal.ZERO) > 0) changeStock(output.getWarehouse(), output.getProduct(), output.getReceivedQuantity().negate(), memo + " - عكس استلام منتج");
    }

    private void dispatchOutstandingMaterials(ExternalManufacturingOrder order, String memo) {
        Map<String, BigDecimal> returned = order.getReturns().stream().collect(Collectors.groupingBy(r -> stockKey(r.getWarehouse().getId(), r.getProduct().getId()), Collectors.reducing(BigDecimal.ZERO, ExternalManufacturingReturn::getQuantity, BigDecimal::add)));
        for (ExternalManufacturingMaterial material : order.getMaterials()) {
            BigDecimal outstanding = material.getQuantitySent().subtract(returned.getOrDefault(stockKey(material.getWarehouse().getId(), material.getProduct().getId()), BigDecimal.ZERO));
            if (outstanding.compareTo(BigDecimal.ZERO) > 0) changeStock(material.getWarehouse(), material.getProduct(), outstanding.negate(), memo);
        }
    }

    private void restoreOutstandingMaterials(ExternalManufacturingOrder order, String memo) {
        Map<String, BigDecimal> returned = order.getReturns().stream().collect(Collectors.groupingBy(r -> stockKey(r.getWarehouse().getId(), r.getProduct().getId()), Collectors.reducing(BigDecimal.ZERO, ExternalManufacturingReturn::getQuantity, BigDecimal::add)));
        for (ExternalManufacturingMaterial material : order.getMaterials()) {
            BigDecimal outstanding = material.getQuantitySent().subtract(returned.getOrDefault(stockKey(material.getWarehouse().getId(), material.getProduct().getId()), BigDecimal.ZERO));
            if (outstanding.compareTo(BigDecimal.ZERO) > 0) changeStock(material.getWarehouse(), material.getProduct(), outstanding, memo);
        }
    }

    private void reverseReceivedProducts(ExternalManufacturingOrder order, String memo) {
        for (ExternalManufacturingProduct output : order.getProducts()) {
            if (output.getReceivedQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;
            try {
                changeStock(output.getWarehouse(), output.getProduct(), output.getReceivedQuantity().negate(),
                        memo + " - عكس استلام منتج");
            } catch (InsufficientStockException exception) {
                throw new BusinessRuleException("لا يمكن إلغاء أمر التصنيع: كمية المنتج النهائي المتاحة غير كافية في المخزن.");
            }
        }
    }

    private void restoreReceivedProducts(ExternalManufacturingOrder order, String memo) {
        for (ExternalManufacturingProduct output : order.getProducts())
            if (output.getReceivedQuantity().compareTo(BigDecimal.ZERO) > 0)
                changeStock(output.getWarehouse(), output.getProduct(), output.getReceivedQuantity(),
                        memo + " - إعادة استلام منتج");
    }

    private void changeStock(Warehouse warehouse, Product product, BigDecimal delta, String memo) { changeStock(warehouse, product, delta, memo, true); }
    private void changeStock(Warehouse warehouse, Product product, BigDecimal delta, String memo, boolean record) {
        if (delta.compareTo(BigDecimal.ZERO) == 0) return;
        warehouseRepository.findByIdForUpdate(warehouse.getId())
                .orElseThrow(() -> new ResourceNotFoundException("المخزن غير موجود: " + warehouse.getId()));
        WarehouseStock stock = stockRepository.findByWarehouseIdAndProductIdForUpdate(warehouse.getId(), product.getId()).orElse(null);
        if (stock == null) {
            if (delta.compareTo(BigDecimal.ZERO) < 0) throw new InsufficientStockException(product.getId(), warehouse.getId(), delta.negate(), BigDecimal.ZERO);
            stock = new WarehouseStock(); stock.setWarehouse(warehouse); stock.setProduct(product); stock.setQuantity(BigDecimal.ZERO);
        }
        BigDecimal next = stock.getQuantity().add(delta);
        if (next.compareTo(BigDecimal.ZERO) < 0) throw new InsufficientStockException(product.getId(), warehouse.getId(), delta.negate(), stock.getQuantity());
        stock.setQuantity(next); stockRepository.save(stock);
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
}
