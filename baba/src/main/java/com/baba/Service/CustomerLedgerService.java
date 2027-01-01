package com.baba.Service;

import com.baba.enums.InvoiceStatus;
import com.baba.enums.StockOperationType;
import com.baba.enums.TransactionType;
import com.baba.repository.CustomerLedgerQueryRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.TransactionRepository;
import com.baba.security.CustomerPrivacyAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class CustomerLedgerService {
    private final CustomerService customers;
    private final InvoiceRepository invoices;
    private final TransactionRepository transactions;
    private final StockReturnWasteRepository returns;
    private final CustomerLedgerQueryRepository ledgerQuery;

    public CustomerLedgerService(CustomerService customers, InvoiceRepository invoices,
                                 TransactionRepository transactions, StockReturnWasteRepository returns,
                                 CustomerLedgerQueryRepository ledgerQuery) {
        this.customers = customers;
        this.invoices = invoices;
        this.transactions = transactions;
        this.returns = returns;
        this.ledgerQuery = ledgerQuery;
    }

    public record Entry(String kind, Long id, String reference, LocalDateTime occurredAt,
                        BigDecimal debit, BigDecimal credit, BigDecimal balance,
                        String paymentMethod, String transactionType, String notes) {}

    public record LedgerPage(List<Entry> content, int page, int size, long totalElements,
                             boolean hasNext, BigDecimal currentBalance,
                             BigDecimal purchasesTotal) {}

    @Transactional(readOnly = true)
    public LedgerPage forCustomerPage(Long customerId, int page, int size, String keyword) {
        page = Math.max(0, page);
        size = Math.max(1, Math.min(size, 100));
        customers.getCustomer(customerId); // Keep the existing access and privacy check.
        String term = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<String> incoming = TransactionType.incomingTypes().stream().map(Enum::name).toList();
        boolean canSeePrivate = CustomerPrivacyAccess.isAdmin();
        var totals = ledgerQuery.totals(customerId, term, incoming, canSeePrivate);
        long offset = (long) page * size;
        List<Entry> content = ledgerQuery.page(customerId, term, incoming, canSeePrivate, offset, size).stream()
                .map(row -> new Entry(row.kind(), row.id(), row.reference(), row.occurredAt(),
                        row.debit(), row.credit(), row.balance(), row.paymentMethod(),
                        row.transactionType(), row.notes()))
                .toList();
        return new LedgerPage(content, page, size, totals.matches(),
                totals.matches() > offset + size, totals.balance(),
                totals.purchasesTotal() == null ? BigDecimal.ZERO : totals.purchasesTotal());
    }

    @Transactional(readOnly = true)
    public List<Entry> forCustomer(Long customerId) {
        customers.getCustomer(customerId); // Also enforces the existing customer privacy filter.
        List<Entry> events = new ArrayList<>();
        invoices.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .filter(i -> i.getStatus() == InvoiceStatus.CONFIRMED)
                .forEach(i -> events.add(new Entry(i.getDirection() == com.baba.enums.InvoiceDirection.PURCHASE
                        ? "PURCHASE" : "INVOICE", i.getId(), i.getInvoiceNumber(), i.getCreatedAt(),
                        i.getDirection() == com.baba.enums.InvoiceDirection.PURCHASE ? BigDecimal.ZERO : zero(i.getTotal()),
                        i.getDirection() == com.baba.enums.InvoiceDirection.PURCHASE ? zero(i.getTotal()) : BigDecimal.ZERO,
                        null, null, null, i.getNotes())));
        transactions.findForCustomerLedger(customerId).forEach(t -> events.add(new Entry(
                "TRANSACTION", t.getId(), t.getReference(), t.getCreatedAt(),
                t.getType() != null && t.getType().isOutgoing() ? zero(t.getAmount()) : BigDecimal.ZERO,
                t.getType() != null && t.getType().isIncoming() ? zero(t.getAmount()) : BigDecimal.ZERO,
                null, t.getPaymentMethod() == null ? null : t.getPaymentMethod().name(), t.getType() == null ? null : t.getType().name(), t.getNotes())));
        returns.findByCustomerId(customerId).forEach(r -> {
            BigDecimal credit = r.getType() == StockOperationType.RETURN ? zero(r.getTotalValue())
                    : zero(r.getSoldUnitPrice()).multiply(zero(r.getQuantity()));
            events.add(new Entry("RETURN", r.getId(), r.getOperationNumber(),
                    r.getOperationDate().atTime(LocalTime.MAX), BigDecimal.ZERO, credit,
                    null, null, null, r.getNotes()));
        });
        events.sort(Comparator.comparing(Entry::occurredAt)
                .thenComparingInt(e -> switch (e.kind()) {
                    case "INVOICE", "PURCHASE" -> 0;
                    case "TRANSACTION" -> 1;
                    default -> 2;
                })
                .thenComparing(Entry::id));
        List<Entry> ledger = new ArrayList<>(events.size());
        BigDecimal balance = BigDecimal.ZERO;
        for (Entry event : events) {
            balance = balance.add(event.debit()).subtract(event.credit());
            ledger.add(new Entry(event.kind(), event.id(), event.reference(), event.occurredAt(),
                    event.debit(), event.credit(), balance, event.paymentMethod(), event.transactionType(), event.notes()));
        }
        return ledger;
    }
    private static BigDecimal zero(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
}
