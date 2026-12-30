package com.baba.security;

import com.baba.Service.CustomerLedgerService;
import com.baba.entity.*;
import com.baba.enums.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class CustomerLedgerPagingTests {
    @Autowired EntityManager em;
    @Autowired CustomerLedgerService ledger;

    @Test
    void pagedLedgerMatchesFullLedgerForTiesSearchAndBalances() {
        Customer customer = new Customer();
        customer.setName("Paged ledger customer");
        customer.setCategory(CustomerCategory.BIG_WHOLESALE);
        em.persist(customer);
        Product product = new Product();
        product.setName("Paged ledger product");
        em.persist(product);
        Warehouse warehouse = new Warehouse();
        warehouse.setName("Paged ledger warehouse");
        em.persist(warehouse);
        LocalDateTime time = LocalDate.now().atTime(8, 30);
        Invoice sale = invoice(customer, "LEDGER-SALE-" + System.nanoTime(), InvoiceDirection.SALE, "100", time);
        invoice(customer, "PUR-LEDGER-" + System.nanoTime(), InvoiceDirection.PURCHASE, "40", time);
        transaction(customer, null, TransactionType.INCOME, "20", time, "receipt note café");
        transaction(null, sale, TransactionType.EXPENSE, "5", time.plusNanos(123_000_000), "payment note");
        StockReturnWaste operation = new StockReturnWaste();
        operation.setOperationNumber("LED-" + Long.toHexString(System.nanoTime()));
        operation.setCustomer(customer);
        operation.setProduct(product);
        operation.setWarehouse(warehouse);
        operation.setType(StockOperationType.RETURN);
        operation.setQuantity(BigDecimal.valueOf(1));
        operation.setOperationDate(time.toLocalDate());
        operation.setTotalValue(BigDecimal.TEN);
        em.persist(operation);
        em.flush();

        List<CustomerLedgerService.Entry> full = ledger.forCustomer(customer.getId());
        assertEquals(5, full.size());
        assertEquals(0, full.get(full.size() - 1).balance().compareTo(new BigDecimal("35")));
        for (String keyword : List.of("", "ledger", "receipt note", "cafe", "café", "T08:30",
                "T08:30:00", "T08:30:00.123", "T08:30:00.123000",
                time.toLocalDate().toString(), "missing")) {
            String term = keyword.toLowerCase(Locale.ROOT);
            List<CustomerLedgerService.Entry> matches = full.stream().filter(entry -> term.isEmpty()
                    || (entry.reference() != null && entry.reference().toLowerCase(Locale.ROOT).contains(term))
                    || entry.occurredAt().toString().toLowerCase(Locale.ROOT).contains(term)
                    || (entry.notes() != null && entry.notes().toLowerCase(Locale.ROOT).contains(term))).toList();
            for (int page = 0; page < 4; page++) {
                int end = Math.max(0, matches.size() - page * 2);
                int start = Math.max(0, end - 2);
                var actual = ledger.forCustomerPage(customer.getId(), page, 2, keyword);
                assertEquals(matches.size(), actual.totalElements(), keyword);
                assertEquals(start > 0, actual.hasNext(), keyword);
                assertEquals(0, actual.currentBalance().compareTo(full.get(full.size() - 1).balance()), keyword);
                assertEquals(end - start, actual.content().size(), keyword);
                for (int index = 0; index < end - start; index++) {
                    var expected = matches.get(start + index);
                    var row = actual.content().get(index);
                    assertEquals(expected.kind(), row.kind(), keyword);
                    assertEquals(expected.id(), row.id(), keyword);
                    assertEquals(expected.reference(), row.reference(), keyword);
                    assertEquals(expected.occurredAt(), row.occurredAt(), keyword);
                    assertEquals(0, expected.debit().compareTo(row.debit()), keyword);
                    assertEquals(0, expected.credit().compareTo(row.credit()), keyword);
                    assertEquals(0, expected.balance().compareTo(row.balance()), keyword);
                    assertEquals(expected.paymentMethod(), row.paymentMethod(), keyword);
                    assertEquals(expected.transactionType(), row.transactionType(), keyword);
                    assertEquals(expected.notes(), row.notes(), keyword);
                }
            }
        }
    }

    private Invoice invoice(Customer customer, String number, InvoiceDirection direction,
                            String total, LocalDateTime time) {
        Invoice invoice = new Invoice();
        invoice.setCustomer(customer);
        invoice.setInvoiceNumber(number);
        invoice.setType(InvoiceType.BIG_WHOLESALE);
        invoice.setDirection(direction);
        invoice.setStatus(InvoiceStatus.CONFIRMED);
        invoice.setCreatedAt(time);
        invoice.setTotal(new BigDecimal(total));
        em.persist(invoice);
        return invoice;
    }

    private void transaction(Customer customer, Invoice invoice, TransactionType type,
                             String amount, LocalDateTime time, String note) {
        Transaction transaction = new Transaction();
        transaction.setCustomer(customer);
        transaction.setInvoice(invoice);
        transaction.setType(type);
        transaction.setPaymentMethod(PaymentMethod.CASH);
        transaction.setAmount(new BigDecimal(amount));
        transaction.setCreatedAt(time);
        transaction.setNotes(note);
        em.persist(transaction);
    }
}
