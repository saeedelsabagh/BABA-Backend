package com.baba.repository;

import com.baba.entity.ExternalManufacturingOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.Optional;

public interface ExternalManufacturingOrderRepository extends JpaRepository<ExternalManufacturingOrder, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select order from ExternalManufacturingOrder order where order.id = :id")
    Optional<ExternalManufacturingOrder> findByIdForUpdate(@Param("id") Long id);
    List<ExternalManufacturingOrder> findAllByOrderByOrderDateDescIdDesc();

    // Page of order ids only. The DTO embeds materials/products/returns, so
    // the service pages the ids first and then loads those orders; a join
    // fetch of the collections would duplicate rows and break pagination.
    // Keyword matches the id, order number or factory (manufacturer) name.
    @Query("select order.id from ExternalManufacturingOrder order " +
            "where (:keyword = '' " +
            "or cast(order.id as string) like concat('%', :keyword, '%') " +
            "or lower(coalesce(order.orderNumber, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(order.manufacturer, '')) like lower(concat('%', :keyword, '%'))) " +
            "and (:factory is null or order.manufacturer = :factory) " +
            "and (:status is null or order.status = :status) " +
            "and (:fromDate is null or order.orderDate >= :fromDate) " +
            "and (:toDate is null or order.orderDate <= :toDate)")
    Page<Long> searchPageIds(@Param("keyword") String keyword,
                             @Param("factory") String factory,
                             @Param("status") com.baba.enums.ExternalManufacturingStatus status,
                             @Param("fromDate") LocalDate fromDate,
                             @Param("toDate") LocalDate toDate,
                             Pageable pageable);

    @Query("select order from ExternalManufacturingOrder order where order.id in :ids")
    List<ExternalManufacturingOrder> findByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select distinct order.manufacturer from ExternalManufacturingOrder order " +
            "where order.manufacturer is not null and trim(order.manufacturer) <> '' " +
            "order by order.manufacturer asc")
    List<String> findDistinctFactories();
}
