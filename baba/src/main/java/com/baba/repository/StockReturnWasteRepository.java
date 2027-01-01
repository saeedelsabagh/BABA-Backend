package com.baba.repository;

import com.baba.entity.StockReturnWaste;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.List;
import java.util.Collection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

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

    // Paginated search for the returns/waste screen: keyword matches the id,
    // operation number, product name/code, customer name, reference number
    // or notes. Ordering is supplied by the Pageable
    // (operationDate desc, id desc), matching findAllByOrderByOperationDateDescIdDesc.
    @Query("select operation from StockReturnWaste operation " +
            "join operation.product product left join operation.customer customer " +
            "where (:keyword = '' " +
            "or cast(operation.id as string) like concat('%', :keyword, '%') " +
            "or lower(coalesce(operation.operationNumber, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(customer.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(operation.customerDisplayName, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(operation.referenceNumber, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(operation.notes, '')) like lower(concat('%', :keyword, '%'))) " +
            "and (:type is null or operation.type = :type) " +
            "and (:warehouseId is null or operation.warehouse.id = :warehouseId) " +
            "and (:fromDate is null or operation.operationDate >= :fromDate) " +
            "and (:toDate is null or operation.operationDate <= :toDate)")
    Page<StockReturnWaste> searchPage(@Param("keyword") String keyword,
                                      @Param("type") com.baba.enums.StockOperationType type,
                                      @Param("warehouseId") Long warehouseId,
                                      @Param("fromDate") LocalDate fromDate,
                                      @Param("toDate") LocalDate toDate,
                                      Pageable pageable);

    // Totals for the returns/waste cards: return count, waste count,
    // waste value, returns value and the value of all operations.
    // The keyword predicate is exactly the searchPage one, so a
    // keyword-filtered summary covers the same rows as the filtered
    // page; an empty keyword covers everything.
    @Query("select coalesce(sum(case when operation.type = com.baba.enums.StockOperationType.RETURN then 1 else 0 end), 0), " +
            "coalesce(sum(case when operation.type = com.baba.enums.StockOperationType.WASTE then 1 else 0 end), 0), " +
            "coalesce(sum(case when operation.type = com.baba.enums.StockOperationType.WASTE then operation.totalValue else 0 end), 0), " +
            "coalesce(sum(case when operation.type = com.baba.enums.StockOperationType.RETURN then operation.totalValue else 0 end), 0), " +
            "coalesce(sum(operation.totalValue), 0) " +
            "from StockReturnWaste operation " +
            "join operation.product product left join operation.customer customer " +
            "where (:keyword = '' " +
            "or cast(operation.id as string) like concat('%', :keyword, '%') " +
            "or lower(coalesce(operation.operationNumber, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(customer.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(operation.customerDisplayName, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(operation.referenceNumber, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(operation.notes, '')) like lower(concat('%', :keyword, '%')))")
    List<Object[]> summarize(@Param("keyword") String keyword);
}
