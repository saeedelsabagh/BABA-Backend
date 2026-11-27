package com.baba.repository;

import com.baba.entity.InvoiceItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Collection;
import java.util.Optional;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItem, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select item from InvoiceItem item where item.id = :id")
    Optional<InvoiceItem> findByIdForUpdate(@Param("id") Long id);

    @Query("select item.invoice.id as invoiceId, sum(item.discount) as discount from InvoiceItem item " +
            "where item.active = true group by item.invoice.id")
    List<InvoiceItemDiscountProjection> sumDiscountByInvoice();

    @Query("select coalesce(sum(item.discount), 0) from InvoiceItem item join item.invoice i " +
            "where item.active = true and " + InvoiceRepository.DASHBOARD_INCLUDED_SALE)
    java.math.BigDecimal dashboardDiscountTotal();

    List<InvoiceItem> findByInvoiceId(Long invoiceId);

    @Query("select item from InvoiceItem item join fetch item.product " +
            "where item.invoice.id = :invoiceId and item.active = true order by item.id")
    List<InvoiceItem> findByInvoiceIdAndActiveTrue(@Param("invoiceId") Long invoiceId);

    @Query("select item from InvoiceItem item join fetch item.product " +
            "where item.invoice.id in :invoiceIds and item.active = true order by item.id")
    List<InvoiceItem> findByInvoiceIdInAndActiveTrue(@Param("invoiceIds") Collection<Long> invoiceIds);

    List<InvoiceItem> findByProductId(Long productId);

    boolean existsByProductId(Long productId);
}
