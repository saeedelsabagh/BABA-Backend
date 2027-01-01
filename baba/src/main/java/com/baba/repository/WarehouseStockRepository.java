package com.baba.repository;

import com.baba.entity.WarehouseStock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
            "where stock.quantity <= stock.lowStockThreshold " +
            "order by stock.quantity asc, product.name asc, warehouse.name asc")
    List<WarehouseStock> findLowStockItems();

    @Query("select count(stock) from WarehouseStock stock " +
            "where stock.quantity <= stock.lowStockThreshold")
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
            "where (:keyword = '' " +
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
            "and (:keyword = '' " +
            "or replace(lower(product.name), ' ', '') like lower(concat('%', replace(:keyword, ' ', ''), '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%'))) " +
            "order by product.name, warehouse.name")
    List<WarehouseStock> searchAvailableInWarehouse(
            @Param("warehouseId") Long warehouseId,
            @Param("keyword") String keyword
    );

    // Paginated low-stock search (quantity at or below the threshold),
    // keyword on product name/code or warehouse name, same ordering as
    // findLowStockItems with the id as a stable tie-breaker.
    @Query("select stock from WarehouseStock stock " +
            "join stock.product product join stock.warehouse warehouse " +
            "where stock.quantity <= stock.lowStockThreshold " +
            "and (:keyword = '' " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(warehouse.name, '')) like lower(concat('%', :keyword, '%'))) " +
            "and (:warehouseId is null or warehouse.id = :warehouseId) " +
            "order by stock.quantity asc, product.name asc, warehouse.name asc, stock.id asc")
    Page<WarehouseStock> searchLowStockPage(@Param("keyword") String keyword,
                                            @Param("warehouseId") Long warehouseId,
                                            Pageable pageable);

    // Paginated items of one warehouse, keyword on product name/code/unit
    // or id, ordered by product name like findByWarehouseIdOrderByProductNameAsc.
    @Query("select stock from WarehouseStock stock " +
            "join stock.product product " +
            "where stock.warehouse.id = :warehouseId " +
            "and (:keyword = '' " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.unit, '')) like lower(concat('%', :keyword, '%')) " +
            "or cast(product.id as string) like concat('%', :keyword, '%') " +
            "or cast(stock.id as string) like concat('%', :keyword, '%')) " +
            "order by product.name asc, stock.id asc")
    Page<WarehouseStock> searchWarehouseItemsPage(@Param("warehouseId") Long warehouseId,
                                                  @Param("keyword") String keyword,
                                                  Pageable pageable);
}
