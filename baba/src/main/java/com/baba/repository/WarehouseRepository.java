package com.baba.repository;

import com.baba.entity.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.List;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    List<Warehouse> findAllByOrderByNameAsc();

    Optional<Warehouse> findByName(String name);

    boolean existsByName(String name);
}
