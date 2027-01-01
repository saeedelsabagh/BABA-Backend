package com.baba.repository;

import com.baba.entity.InventoryMovement;
import com.baba.enums.MovementType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select movement from InventoryMovement movement where movement.id = :movementId")
    Optional<InventoryMovement> findByIdForUpdate(@Param("movementId") Long movementId);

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

    @Query("select movement.invoiceItem.id, movement.warehouse.id " +
            "from InventoryMovement movement where " +
            "((movement.invoiceItem.id in :saleItemIds and movement.type = com.baba.enums.MovementType.OUT) " +
            "or (movement.invoiceItem.id in :purchaseItemIds and movement.type = com.baba.enums.MovementType.IN)) " +
            "and not exists (select 1 from InventoryMovement newer " +
            "where newer.invoiceItem = movement.invoiceItem and newer.type = movement.type " +
            "and (newer.createdAt > movement.createdAt " +
            "or (newer.createdAt = movement.createdAt and newer.id > movement.id)))")
    List<Object[]> findLatestWarehouseByInvoiceItemIds(@Param("saleItemIds") List<Long> saleItemIds,
                                                       @Param("purchaseItemIds") List<Long> purchaseItemIds);

    boolean existsByProductId(Long productId);

    boolean existsByWarehouseId(Long warehouseId);

    boolean existsByWarehouseIdAndProductId(Long warehouseId, Long productId);

    boolean existsByNotesStartingWith(String prefix);

    // Paginated search for the stock-movements screen: keyword matches the
    // product name, warehouse name, notes or the movement id. Ordering is
    // supplied by the Pageable (createdAt desc, id desc).
    @Query("select movement from InventoryMovement movement " +
            "join movement.product product join movement.warehouse warehouse " +
            "where (:keyword = '' " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(warehouse.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(movement.notes, '')) like lower(concat('%', :keyword, '%')) " +
            "or cast(movement.id as string) like concat('%', :keyword, '%')) " +
            "and (:warehouseId is null or warehouse.id = :warehouseId) " +
            "and (:productId is null or product.id = :productId) " +
            "and (:type is null or movement.type = :type) " +
            "and (:fromDate is null or movement.createdAt >= :fromDate) " +
            "and (:toDate is null or movement.createdAt < :toDate)")
    Page<InventoryMovement> searchPage(@Param("keyword") String keyword,
                                       @Param("warehouseId") Long warehouseId,
                                       @Param("productId") Long productId,
                                       @Param("type") MovementType type,
                                       @Param("fromDate") LocalDateTime fromDate,
                                       @Param("toDate") LocalDateTime toDate,
                                       Pageable pageable);

    // Same filters as searchPage, aggregated over every matching movement:
    // total count, IN count and OUT count (ADJUSTMENT counts in total only).
    @Query("select count(movement), " +
            "coalesce(sum(case when movement.type = com.baba.enums.MovementType.IN then 1 else 0 end), 0), " +
            "coalesce(sum(case when movement.type = com.baba.enums.MovementType.OUT then 1 else 0 end), 0) " +
            "from InventoryMovement movement " +
            "join movement.product product join movement.warehouse warehouse " +
            "where (:keyword = '' " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(warehouse.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(movement.notes, '')) like lower(concat('%', :keyword, '%')) " +
            "or cast(movement.id as string) like concat('%', :keyword, '%')) " +
            "and (:warehouseId is null or warehouse.id = :warehouseId) " +
            "and (:productId is null or product.id = :productId) " +
            "and (:type is null or movement.type = :type) " +
            "and (:fromDate is null or movement.createdAt >= :fromDate) " +
            "and (:toDate is null or movement.createdAt < :toDate)")
    List<Object[]> summarizePage(@Param("keyword") String keyword,
                                 @Param("warehouseId") Long warehouseId,
                                 @Param("productId") Long productId,
                                 @Param("type") MovementType type,
                                 @Param("fromDate") LocalDateTime fromDate,
                                 @Param("toDate") LocalDateTime toDate);
}
