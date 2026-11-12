package com.baba.repository;

import com.baba.entity.InvoiceItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Collection;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItem, Long> {

    @Query("select item.invoice.id as invoiceId, sum(item.discount) as discount from InvoiceItem item " +
            "where item.active = true group by item.invoice.id")
    List<InvoiceItemDiscountProjection> sumDiscountByInvoice();

    List<InvoiceItem> findByInvoiceId(Long invoiceId);

    List<InvoiceItem> findByInvoiceIdAndActiveTrue(Long invoiceId);

    List<InvoiceItem> findByInvoiceIdInAndActiveTrue(Collection<Long> invoiceIds);

    List<InvoiceItem> findByProductId(Long productId);

    boolean existsByProductId(Long productId);
}
