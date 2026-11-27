package com.baba.repository;

import com.baba.entity.WarehouseStock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WarehouseStockRepository extends JpaRepository<WarehouseStock, Long> {

    boolean existsByProductId(Long productId);

    boolean existsByWarehouseId(Long warehouseId);

    boolean existsByWarehouseIdAndProductId(Long warehouseId, Long productId);

    List<WarehouseStock> findByWarehouseId(Long warehouseId);

    List<WarehouseStock> findByWarehouseIdOrderByProductNameAsc(Long warehouseId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select stock from WarehouseStock stock where stock.id = :stockId")
    Optional<WarehouseStock> findByIdForUpdate(@Param("stockId") Long stockId);

    Optional<WarehouseStock> findByWarehouseIdAndProductId(Long warehouseId, Long productId);

    @Query("select stock from WarehouseStock stock " +
            "join fetch stock.product product " +
            "join fetch stock.warehouse warehouse " +
            "where product.active = true and stock.lowStockThreshold > 0 and stock.quantity <= stock.lowStockThreshold " +
            "order by stock.quantity asc, product.name asc, warehouse.name asc")
    List<WarehouseStock> findLowStockItems();

    @Query("select count(stock) from WarehouseStock stock " +
            "where stock.product.active = true and stock.lowStockThreshold > 0 and stock.quantity <= stock.lowStockThreshold")
    long countLowStockItems();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select stock from WarehouseStock stock " +
            "where stock.warehouse.id = :warehouseId and stock.product.id = :productId")
    Optional<WarehouseStock> findByWarehouseIdAndProductIdForUpdate(
            @Param("warehouseId") Long warehouseId,
            @Param("productId") Long productId
    );

    List<WarehouseStock> findByProductId(Long productId);

    @Query("select stock from WarehouseStock stock " +
            "join fetch stock.product product " +
            "join fetch stock.warehouse warehouse " +
            "where stock.quantity > 0 " +
            "and (:keyword = '' " +
            "or replace(lower(product.name), ' ', '') like lower(concat('%', replace(:keyword, ' ', ''), '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%'))) " +
            "order by product.name, warehouse.name")
    List<WarehouseStock> searchAvailableAcrossWarehouses(
            @Param("keyword") String keyword
    );

    @Query("select stock from WarehouseStock stock " +
            "join fetch stock.product product " +
            "join fetch stock.warehouse warehouse " +
            "where warehouse.id = :warehouseId " +
            "and stock.quantity > 0 " +
            "and (:keyword = '' " +
            "or replace(lower(product.name), ' ', '') like lower(concat('%', replace(:keyword, ' ', ''), '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%'))) " +
            "order by product.name, warehouse.name")
    List<WarehouseStock> searchAvailableInWarehouse(
            @Param("warehouseId") Long warehouseId,
            @Param("keyword") String keyword
    );
}
