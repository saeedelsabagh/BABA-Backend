package com.baba.repository;

import com.baba.entity.ExternalManufacturingOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface ExternalManufacturingOrderRepository extends JpaRepository<ExternalManufacturingOrder, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select order from ExternalManufacturingOrder order where order.id = :id")
    Optional<ExternalManufacturingOrder> findByIdForUpdate(@Param("id") Long id);
    List<ExternalManufacturingOrder> findAllByOrderByOrderDateDescIdDesc();
}
