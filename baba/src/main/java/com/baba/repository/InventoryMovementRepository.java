package com.baba.repository;

import com.baba.entity.InventoryMovement;
import com.baba.enums.MovementType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, Long> {

    List<InventoryMovement> findByProductId(Long productId);

    List<InventoryMovement> findByWarehouseId(Long warehouseId);

    List<InventoryMovement> findByType(MovementType type);

    List<InventoryMovement> findByInvoiceItemId(Long invoiceItemId);

    List<InventoryMovement> findByInvoiceItemIdOrderByCreatedAtDescIdDesc(Long invoiceItemId);

    boolean existsByProductId(Long productId);

    boolean existsByWarehouseId(Long warehouseId);

    boolean existsByWarehouseIdAndProductId(Long warehouseId, Long productId);
}
