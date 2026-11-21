package com.baba.repository;

import com.baba.entity.Transaction;
import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.time.LocalDateTime;
import java.math.BigDecimal;
public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    List<Transaction> findAllByOrderByCreatedAtDesc();

    List<Transaction> findByCustomerId(Long customerId);

    boolean existsByCustomerId(Long customerId);

    List<Transaction> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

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
}
