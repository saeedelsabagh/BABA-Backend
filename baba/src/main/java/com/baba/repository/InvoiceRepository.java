package com.baba.repository;

import com.baba.entity.Invoice;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Collection;
import java.util.Optional;
import java.time.LocalDateTime;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
    String DASHBOARD_SALE = "(i.direction is null or i.direction = com.baba.enums.InvoiceDirection.SALE)";
    String DASHBOARD_PURCHASE = "(i.direction = com.baba.enums.InvoiceDirection.PURCHASE)";
    String DASHBOARD_INCLUDED_SALE = DASHBOARD_SALE + " and (i.status = com.baba.enums.InvoiceStatus.CONFIRMED " +
            "or (i.type = com.baba.enums.InvoiceType.SMALL_WHOLESALE " +
            "and i.status <> com.baba.enums.InvoiceStatus.CANCELLED))";

    @Query("select i.type, count(i), coalesce(sum(i.total), 0), coalesce(sum(i.subtotal), 0), " +
            "coalesce(sum(i.discount), 0) from Invoice i where " + DASHBOARD_INCLUDED_SALE + " group by i.type")
    List<Object[]> dashboardSalesByType();

    @Query("select month(i.createdAt), coalesce(sum(i.total), 0) from Invoice i where " +
            DASHBOARD_INCLUDED_SALE + " and i.createdAt >= :start and i.createdAt < :end group by month(i.createdAt)")
    List<Object[]> dashboardMonthlySales(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("select i.customer.id, coalesce(sum(case when " + DASHBOARD_PURCHASE +
            " and i.status = com.baba.enums.InvoiceStatus.CONFIRMED then -i.total " +
            "when " + DASHBOARD_INCLUDED_SALE + " then i.total else 0 end), 0) " +
            "from Invoice i where i.customer is not null group by i.customer.id")
    List<Object[]> dashboardCustomerInvoiceBalances();

    @Query("select i.id, i.total from Invoice i where i.customer is null and " + DASHBOARD_INCLUDED_SALE)
    List<Object[]> dashboardAnonymousInvoiceBalances();

    List<Invoice> findAllByOrderByCreatedAtDesc();

    @Query("select i from Invoice i left join fetch i.customer c where " + DASHBOARD_SALE +
            " and i.status = com.baba.enums.InvoiceStatus.CONFIRMED " +
            "and i.createdAt >= :start and i.createdAt < :end " +
            "and (:customerId is null or c.id = :customerId) " +
            "and (:invoiceType is null or i.type = :invoiceType) order by i.createdAt desc")
    List<Invoice> findReturnableSales(@Param("start") LocalDateTime start,
                                      @Param("end") LocalDateTime end,
                                      @Param("customerId") Long customerId,
                                      @Param("invoiceType") InvoiceType invoiceType);

    @Query("select i from Invoice i left join fetch i.customer")
    List<Invoice> findAllWithCustomer();

    Optional<Invoice> findByInvoiceNumber(String invoiceNumber);

    boolean existsByInvoiceNumber(String invoiceNumber);

    boolean existsByInvoiceNumberAndIdNot(String invoiceNumber, Long id);

    List<Invoice> findByCustomerId(Long customerId);

    boolean existsByCustomerId(Long customerId);

    List<Invoice> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    @Query("select count(i), coalesce(sum(i.total), 0) from Invoice i " +
            "where i.customer.id = :customerId and i.direction = com.baba.enums.InvoiceDirection.SALE " +
            "and i.status = com.baba.enums.InvoiceStatus.CONFIRMED")
    List<Object[]> summarizeCustomerSales(@Param("customerId") Long customerId);

    List<Invoice> findByStatus(InvoiceStatus status);

    List<Invoice> findByStatusOrderByCreatedAtDesc(InvoiceStatus status);

    List<Invoice> findByType(InvoiceType type);

    // Shared by searchPage and summarizePage so the summary always covers
    // exactly the invoices the page filters match.
    String SEARCH_FILTERS = "where (:keyword = '' or lower(i.invoiceNumber) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(c.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(c.phone, '')) like lower(concat('%', :keyword, '%'))) " +
            "and (:status is null or i.status = :status) " +
            "and (:type is null or i.type = :type) " +
            "and (:direction is null or i.direction = :direction or (:direction = com.baba.enums.InvoiceDirection.SALE and i.direction is null)) " +
            "and (:excludeRetailSales = false or i.type <> com.baba.enums.InvoiceType.SMALL_WHOLESALE or i.direction = com.baba.enums.InvoiceDirection.PURCHASE or i.invoiceNumber like 'PUR-%') " +
            "and (:excludeCancelled = false or i.status <> com.baba.enums.InvoiceStatus.CANCELLED) " +
            "and (:customerId is null or c.id = :customerId) " +
            "and (:fromDate is null or i.createdAt >= :fromDate) " +
            "and (:toDate is null or i.createdAt < :toDate)";

    @Query("select i from Invoice i left join i.customer c " + SEARCH_FILTERS)
    Page<Invoice> searchPage(@Param("keyword") String keyword,
                             @Param("status") InvoiceStatus status,
                             @Param("type") InvoiceType type,
                             @Param("direction") com.baba.enums.InvoiceDirection direction,
                             @Param("excludeRetailSales") boolean excludeRetailSales,
                             @Param("excludeCancelled") boolean excludeCancelled,
                             @Param("customerId") Long customerId,
                             @Param("fromDate") LocalDateTime fromDate,
                             @Param("toDate") LocalDateTime toDate,
                             Pageable pageable);

    @Query("select invoice, item from Invoice invoice " +
            "left join fetch invoice.customer " +
            "left join InvoiceItem item on item.invoice = invoice and item.active = true " +
            "left join fetch item.product " +
            "where invoice.id in :invoiceIds " +
            "order by invoice.createdAt desc, invoice.id desc, item.id asc")
    List<Object[]> findPageInvoicesWithActiveItems(@Param("invoiceIds") Collection<Long> invoiceIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select invoice from Invoice invoice where invoice.id = :invoiceId")
    Optional<Invoice> findByIdForUpdate(@Param("invoiceId") Long invoiceId);

    // Count and net total over every invoice matching the searchPage
    // filters. Invoice.total is already net of the invoice discount
    // (subtotal - discount, and subtotal sums line totals that are net of
    // item discounts), so summing it gives the after-discount total.
    @Query("select count(i), coalesce(sum(i.total), 0) from Invoice i left join i.customer c "
            + SEARCH_FILTERS)
    java.util.List<Object[]> summarizePage(@Param("keyword") String keyword,
                                           @Param("status") InvoiceStatus status,
                                           @Param("type") InvoiceType type,
                                           @Param("direction") com.baba.enums.InvoiceDirection direction,
                                           @Param("excludeRetailSales") boolean excludeRetailSales,
                                           @Param("excludeCancelled") boolean excludeCancelled,
                                           @Param("customerId") Long customerId,
                                           @Param("fromDate") LocalDateTime fromDate,
                                           @Param("toDate") LocalDateTime toDate);
}
