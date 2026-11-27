package com.baba.repository;

import com.baba.entity.StockReturnWaste;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.List;
import java.util.Collection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface StockReturnWasteRepository extends JpaRepository<StockReturnWaste, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select operation from StockReturnWaste operation where operation.id = :id")
    Optional<StockReturnWaste> findByIdForUpdate(@Param("id") Long id);

    @Query("select operation.type, coalesce(sum(operation.totalValue), 0) " +
            "from StockReturnWaste operation group by operation.type")
    List<Object[]> dashboardTotals();

    @Query("select operation.customer.id, coalesce(sum(case when " +
            "operation.type = com.baba.enums.StockOperationType.RETURN then operation.totalValue " +
            "else operation.soldUnitPrice * operation.quantity end), 0) " +
            "from StockReturnWaste operation where operation.customer is not null group by operation.customer.id")
    List<Object[]> dashboardCustomerCredits();

    @Query("select operation.invoiceItem.invoice.id, coalesce(sum(case when " +
            "operation.type = com.baba.enums.StockOperationType.RETURN then operation.totalValue " +
            "else operation.soldUnitPrice * operation.quantity end), 0) " +
            "from StockReturnWaste operation where operation.customer is null and operation.invoiceItem is not null " +
            "group by operation.invoiceItem.invoice.id")
    List<Object[]> dashboardAnonymousInvoiceCredits();
    List<StockReturnWaste> findAllByOrderByOperationDateDescIdDesc();
    List<StockReturnWaste> findByCustomerId(Long customerId);
    @Query("select coalesce(sum(operation.totalValue), 0) from StockReturnWaste operation where operation.customer.id = :customerId and operation.type = com.baba.enums.StockOperationType.RETURN")
    java.math.BigDecimal sumReturnsForCustomer(@Param("customerId") Long customerId);
    long countByCustomerIdAndType(Long customerId, com.baba.enums.StockOperationType type);

    @Query("select operation.id from StockReturnWaste operation where operation.invoiceItem.id in :itemIds order by operation.id")
    List<Long> findIdsForInvoiceItems(@Param("itemIds") Collection<Long> itemIds);

    @Query("select operation.id from StockReturnWaste operation where operation.customer.id = :customerId order by operation.id")
    List<Long> findIdsByCustomerId(@Param("customerId") Long customerId);

    @Query("select case when count(operation) > 0 then true else false end from StockReturnWaste operation where operation.invoiceItem.invoice.id = :invoiceId")
    boolean existsForInvoice(@Param("invoiceId") Long invoiceId);
}
