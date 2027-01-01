package com.baba.repository;

import com.baba.entity.Transaction;
import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;
import java.math.BigDecimal;
public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Transaction t where t.id = :transactionId")
    Optional<Transaction> findByIdForUpdate(@Param("transactionId") Long transactionId);

    @Query("select t.type, coalesce(sum(t.amount), 0) from Transaction t group by t.type")
    List<Object[]> dashboardCashFlow();

    @Query("select coalesce(c.id, ic.id), t.type, coalesce(sum(t.amount), 0) " +
            "from Transaction t left join t.customer c left join t.invoice i left join i.customer ic " +
            "where c.id is not null or ic.id is not null " +
            "group by coalesce(c.id, ic.id), t.type")
    List<Object[]> dashboardCustomerBalances();

    @Query("select i.id, t.type, coalesce(sum(t.amount), 0) from Transaction t " +
            "left join t.invoice i left join i.customer ic " +
            "where t.customer is null and i.id is not null and ic.id is null " +
            "group by i.id, t.type")
    List<Object[]> dashboardAnonymousInvoiceBalances();

    @Query("select coalesce(sum(case when " +
            "(i.direction = com.baba.enums.InvoiceDirection.PURCHASE and t.type in :outgoing) or " +
            "((i.direction = com.baba.enums.InvoiceDirection.SALE or i.direction is null) and t.type in :incoming) " +
            "then t.amount else -t.amount end), 0) from Transaction t join t.invoice i where " +
            InvoiceRepository.DASHBOARD_INCLUDED_SALE)
    BigDecimal dashboardInvoicePayments(@Param("incoming") List<TransactionType> incoming,
                                        @Param("outgoing") List<TransactionType> outgoing);

    List<Transaction> findAllByOrderByCreatedAtDesc();

    List<Transaction> findByCustomerId(Long customerId);

    boolean existsByCustomerId(Long customerId);

    @Query("select t from Transaction t where t.customer.id = :customerId " +
            "and (:fromDate is null or t.createdAt >= :fromDate) " +
            "and (:toDate is null or t.createdAt < :toDate)")
    Page<Transaction> findCustomerPage(@Param("customerId") Long customerId,
                                       @Param("fromDate") LocalDateTime fromDate,
                                       @Param("toDate") LocalDateTime toDate,
                                       Pageable pageable);

    @Query("select count(t), coalesce(sum(case when t.type in :incoming then t.amount else 0 end), 0), " +
            "coalesce(sum(case when t.type in :outgoing then t.amount else 0 end), 0) " +
            "from Transaction t where t.customer.id = :customerId " +
            "and (:fromDate is null or t.createdAt >= :fromDate) " +
            "and (:toDate is null or t.createdAt < :toDate)")
    List<Object[]> summarizeCustomerTransactions(@Param("customerId") Long customerId,
                                           @Param("fromDate") LocalDateTime fromDate,
                                           @Param("toDate") LocalDateTime toDate,
                                           @Param("incoming") List<TransactionType> incoming,
                                           @Param("outgoing") List<TransactionType> outgoing);

    @Query("select t from Transaction t left join t.customer c left join t.invoice i " +
            "left join i.customer ic where c.id = :customerId or (c is null and ic.id = :customerId)")
    List<Transaction> findForCustomerLedger(@Param("customerId") Long customerId);

    List<Transaction> findByInvoiceId(Long invoiceId);

    List<Transaction> findByType(TransactionType type);

    @Query("select i.id as invoiceId, sum(case when " +
            "(i.direction = com.baba.enums.InvoiceDirection.PURCHASE and t.type in :outgoing) or " +
            "((i.direction = com.baba.enums.InvoiceDirection.SALE or i.direction is null) and t.type in :incoming) " +
            "then t.amount else -t.amount end) as paid from Transaction t join t.invoice i group by i.id")
    List<InvoicePaymentSummaryProjection> sumInvoiceNetPayments(
            @Param("incoming") List<TransactionType> incoming,
            @Param("outgoing") List<TransactionType> outgoing);

    @Query("select i.id as invoiceId, sum(case when " +
            "(i.direction = com.baba.enums.InvoiceDirection.PURCHASE and t.type in :outgoing) or " +
            "((i.direction = com.baba.enums.InvoiceDirection.SALE or i.direction is null) and t.type in :incoming) " +
            "then t.amount else -t.amount end) as paid from Transaction t join t.invoice i " +
            "where i.id in :invoiceIds group by i.id")
    List<InvoicePaymentSummaryProjection> sumInvoiceNetPaymentsByInvoiceIds(
            @Param("invoiceIds") List<Long> invoiceIds,
            @Param("incoming") List<TransactionType> incoming,
            @Param("outgoing") List<TransactionType> outgoing);

    @Query("select coalesce(sum(case when t.type in :incoming then t.amount else -t.amount end), 0) " +
            "from Transaction t join t.invoice i where i.customer.id = :customerId " +
            "and (i.direction = com.baba.enums.InvoiceDirection.SALE or i.direction is null)")
    BigDecimal sumSaleInvoiceNetPaymentsByCustomer(@Param("customerId") Long customerId,
                                                    @Param("incoming") List<TransactionType> incoming);

    @Query("select t from Transaction t left join t.customer c " +
            "where (:keyword = '' or lower(coalesce(c.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(t.reference, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(t.notes, '')) like lower(concat('%', :keyword, '%'))) " +
            "and (:paymentMethod is null or t.paymentMethod = :paymentMethod) " +
            "and (:customerId is null or c.id = :customerId) " +
            "and (:fromDate is null or t.createdAt >= :fromDate) " +
            "and (:toDate is null or t.createdAt < :toDate)")
    Page<Transaction> searchElectronicPage(@Param("keyword") String keyword,
                                           @Param("paymentMethod") PaymentMethod paymentMethod,
                                           @Param("customerId") Long customerId,
                                           @Param("fromDate") LocalDateTime fromDate,
                                           @Param("toDate") LocalDateTime toDate,
                                           Pageable pageable);

    // Same filters as searchElectronicPage, aggregated over every matching
    // transaction. Received = incoming types, spent = everything else
    // (outgoing types and a missing type), matching the frontend
    // cashDirection mapping where unknown types count as OUT.
    @Query("select count(t), " +
            "coalesce(sum(case when t.type in :incoming then t.amount else 0 end), 0), " +
            "coalesce(sum(case when t.type in :incoming then 0 else t.amount end), 0) " +
            "from Transaction t left join t.customer c " +
            "where (:keyword = '' or lower(coalesce(c.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(t.reference, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(t.notes, '')) like lower(concat('%', :keyword, '%'))) " +
            "and (:paymentMethod is null or t.paymentMethod = :paymentMethod) " +
            "and (:customerId is null or c.id = :customerId) " +
            "and (:fromDate is null or t.createdAt >= :fromDate) " +
            "and (:toDate is null or t.createdAt < :toDate)")
    List<Object[]> summarizeElectronicPage(@Param("keyword") String keyword,
                                           @Param("paymentMethod") PaymentMethod paymentMethod,
                                           @Param("customerId") Long customerId,
                                           @Param("fromDate") LocalDateTime fromDate,
                                           @Param("toDate") LocalDateTime toDate,
                                           @Param("incoming") List<TransactionType> incoming);
}
