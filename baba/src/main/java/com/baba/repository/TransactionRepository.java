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

    List<Transaction> findByPaymentMethodNotOrderByCreatedAtDesc(PaymentMethod paymentMethod);

    List<Transaction> findByCustomerId(Long customerId);

    boolean existsByCustomerId(Long customerId);

    List<Transaction> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    List<Transaction> findByInvoiceId(Long invoiceId);

    List<Transaction> findByType(TransactionType type);

    @Query("select t.invoice.id as invoiceId, sum(t.amount) as paid " +
            "from Transaction t where t.invoice is not null and t.type = :type group by t.invoice.id")
    List<InvoicePaymentSummaryProjection> sumInvoicePaymentsByType(@Param("type") TransactionType type);

    @Query("select t.invoice.id as invoiceId, sum(t.amount) as paid from Transaction t " +
            "where t.invoice.id in :invoiceIds and t.type = :type group by t.invoice.id")
    List<InvoicePaymentSummaryProjection> sumInvoicePaymentsByInvoiceIds(
            @Param("invoiceIds") List<Long> invoiceIds, @Param("type") TransactionType type);

    @Query("select coalesce(sum(t.amount), 0) from Transaction t " +
            "where t.invoice.customer.id = :customerId and t.type = :type")
    BigDecimal sumInvoicePaymentsByCustomer(@Param("customerId") Long customerId,
                                            @Param("type") TransactionType type);

    @Query("select t from Transaction t left join t.customer c " +
            "where t.paymentMethod <> com.baba.enums.PaymentMethod.CASH " +
            "and (:keyword = '' or lower(coalesce(c.name, '')) like lower(concat('%', :keyword, '%')) " +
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
