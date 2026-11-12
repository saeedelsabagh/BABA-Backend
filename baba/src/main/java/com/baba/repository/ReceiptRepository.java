package com.baba.repository;

import com.baba.entity.Receipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReceiptRepository extends JpaRepository<Receipt, Long> {

    Optional<Receipt> findByReceiptNumber(String receiptNumber);

    boolean existsByReceiptNumber(String receiptNumber);

    List<Receipt> findByCustomerId(Long customerId);

    boolean existsByCustomerId(Long customerId);

    List<Receipt> findByInvoiceId(Long invoiceId);
}
