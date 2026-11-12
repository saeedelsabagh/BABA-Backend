package com.baba.repository;

import com.baba.entity.ExternalManufacturingOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ExternalManufacturingOrderRepository extends JpaRepository<ExternalManufacturingOrder, Long> {
    List<ExternalManufacturingOrder> findAllByOrderByOrderDateDescIdDesc();
}
