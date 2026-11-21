package com.baba.repository;

import com.baba.entity.InventoryMovement;
import com.baba.enums.MovementType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, Long> {

    List<InventoryMovement> findByProductId(Long productId);

    List<InventoryMovement> findByWarehouseId(Long warehouseId);

    @org.springframework.data.jpa.repository.Query("select movement from InventoryMovement movement " +
            "join fetch movement.invoiceItem item join fetch item.invoice invoice " +
            "where movement.warehouse.id = :warehouseId and movement.product.id in :productIds " +
            "and movement.type = com.baba.enums.MovementType.IN " +
            "and invoice.invoiceNumber like 'PUR-%' and invoice.status <> com.baba.enums.InvoiceStatus.CANCELLED " +
            "and item.active = true " +
            "order by movement.createdAt desc, movement.id desc")
    List<InventoryMovement> findPurchaseMovementsForWarehouse(
            @org.springframework.data.repository.query.Param("warehouseId") Long warehouseId,
            @org.springframework.data.repository.query.Param("productIds") List<Long> productIds);

    List<InventoryMovement> findByType(MovementType type);

    List<InventoryMovement> findByInvoiceItemId(Long invoiceItemId);

    List<InventoryMovement> findByInvoiceItemIdOrderByCreatedAtDescIdDesc(Long invoiceItemId);

    boolean existsByProductId(Long productId);

    boolean existsByWarehouseId(Long warehouseId);

    boolean existsByWarehouseIdAndProductId(Long warehouseId, Long productId);
}
