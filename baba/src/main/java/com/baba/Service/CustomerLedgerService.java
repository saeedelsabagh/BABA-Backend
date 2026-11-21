package com.baba.Service;

import com.baba.enums.InvoiceStatus;
import com.baba.enums.StockOperationType;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class CustomerLedgerService {
    private final CustomerService customers;
    private final InvoiceRepository invoices;
    private final TransactionRepository transactions;
    private final StockReturnWasteRepository returns;

    public CustomerLedgerService(CustomerService customers, InvoiceRepository invoices,
                                 TransactionRepository transactions, StockReturnWasteRepository returns) {
        this.customers = customers;
        this.invoices = invoices;
        this.transactions = transactions;
        this.returns = returns;
    }

    public record Entry(String kind, Long id, String reference, LocalDateTime occurredAt,
                        BigDecimal debit, BigDecimal credit, BigDecimal balance,
                        String paymentMethod, String transactionType, String notes) {}

    @Transactional(readOnly = true)
    public List<Entry> forCustomer(Long customerId) {
        customers.getCustomer(customerId); // Also enforces the existing customer privacy filter.
        List<Entry> events = new ArrayList<>();
        invoices.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .filter(i -> i.getStatus() == InvoiceStatus.CONFIRMED)
                .forEach(i -> events.add(new Entry(i.getDirection() == com.baba.enums.InvoiceDirection.PURCHASE
                        ? "PURCHASE" : "INVOICE", i.getId(), i.getInvoiceNumber(), i.getCreatedAt(),
                        i.getDirection() == com.baba.enums.InvoiceDirection.PURCHASE ? BigDecimal.ZERO : i.getTotal(),
                        i.getDirection() == com.baba.enums.InvoiceDirection.PURCHASE ? i.getTotal() : BigDecimal.ZERO,
                        null, null, null, i.getNotes())));
        transactions.findForCustomerLedger(customerId).forEach(t -> events.add(new Entry(
                "TRANSACTION", t.getId(), t.getReference(), t.getCreatedAt(),
                t.getType().isOutgoing() ? t.getAmount() : BigDecimal.ZERO,
                t.getType().isIncoming() ? t.getAmount() : BigDecimal.ZERO,
                null, t.getPaymentMethod().name(), t.getType().name(), t.getNotes())));
        returns.findByCustomerId(customerId).forEach(r -> {
            BigDecimal credit = r.getType() == StockOperationType.RETURN ? r.getTotalValue()
                    : r.getSoldUnitPrice().multiply(BigDecimal.valueOf(r.getQuantity()));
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
}
