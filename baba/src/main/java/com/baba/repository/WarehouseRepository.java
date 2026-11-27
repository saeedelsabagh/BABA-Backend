package com.baba.repository;

import com.baba.entity.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Optional;
import java.util.List;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select warehouse from Warehouse warehouse where warehouse.id = :warehouseId")
    Optional<Warehouse> findByIdForUpdate(@Param("warehouseId") Long warehouseId);

    List<Warehouse> findAllByOrderByNameAsc();

    Optional<Warehouse> findByName(String name);

    boolean existsByName(String name);
}
