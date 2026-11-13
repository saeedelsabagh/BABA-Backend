package com.baba.repository;

import com.baba.entity.StockReturnWaste;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Collection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockReturnWasteRepository extends JpaRepository<StockReturnWaste, Long> {
    List<StockReturnWaste> findAllByOrderByOperationDateDescIdDesc();
    List<StockReturnWaste> findByCustomerId(Long customerId);
    @Query("select coalesce(sum(operation.totalValue), 0) from StockReturnWaste operation where operation.customer.id = :customerId and operation.type = com.baba.enums.StockOperationType.RETURN")
    java.math.BigDecimal sumReturnsForCustomer(@Param("customerId") Long customerId);
    long countByCustomerIdAndType(Long customerId, com.baba.enums.StockOperationType type);

    @Query("select operation from StockReturnWaste operation where operation.invoiceItem.id in :itemIds")
    List<StockReturnWaste> findForInvoiceItems(@Param("itemIds") Collection<Long> itemIds);

    @Query("select case when count(operation) > 0 then true else false end from StockReturnWaste operation where operation.invoiceItem.invoice.id = :invoiceId")
    boolean existsForInvoice(@Param("invoiceId") Long invoiceId);
}
