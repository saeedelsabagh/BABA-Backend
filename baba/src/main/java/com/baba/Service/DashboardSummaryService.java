package com.baba.Service;

import com.baba.entity.Invoice;
import com.baba.entity.Transaction;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.StockOperationType;
import com.baba.enums.TransactionType;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.InvoiceItemDiscountProjection;
import com.baba.repository.InvoicePaymentSummaryProjection;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DashboardSummaryService {
    private final InvoiceRepository invoiceRepository;
    private final TransactionRepository transactionRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final CustomerRepository customerRepository;
    private final StockReturnWasteRepository stockReturnWasteRepository;

    public DashboardSummaryService(InvoiceRepository invoiceRepository,
                                   TransactionRepository transactionRepository,
                                   InvoiceItemRepository invoiceItemRepository,
                                   CustomerRepository customerRepository,
                                   StockReturnWasteRepository stockReturnWasteRepository) {
        this.invoiceRepository = invoiceRepository;
        this.transactionRepository = transactionRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.customerRepository = customerRepository;
        this.stockReturnWasteRepository = stockReturnWasteRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getSummary() {
        Map<Long, BigDecimal> paidByInvoice = new LinkedHashMap<>();
        for (InvoicePaymentSummaryProjection row : transactionRepository.sumInvoiceNetPayments(
                TransactionType.incomingTypes(), TransactionType.outgoingTypes())) {
            paidByInvoice.put(row.getInvoiceId(), row.getPaid());
        }
        Map<Long, BigDecimal> discountByInvoice = new LinkedHashMap<>();
        for (InvoiceItemDiscountProjection row : invoiceItemRepository.sumDiscountByInvoice()) {
            discountByInvoice.put(row.getInvoiceId(), row.getDiscount());
        }

        BigDecimal salesBeforeDiscount = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalSales = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        BigDecimal totalReceived = BigDecimal.ZERO;
        BigDecimal totalDisbursed = BigDecimal.ZERO;
        Map<Long, BigDecimal> customerBalances = new LinkedHashMap<>();
        Map<Long, BigDecimal> anonymousInvoiceBalances = new LinkedHashMap<>();
        BigDecimal bigSales = BigDecimal.ZERO;
        BigDecimal mediumSales = BigDecimal.ZERO;
        BigDecimal retailSales = BigDecimal.ZERO;
        long retailCount = 0;
        int currentYear = LocalDate.now().getYear();
        BigDecimal[] monthly = new BigDecimal[12];
        java.util.Arrays.fill(monthly, BigDecimal.ZERO);

        for (Invoice invoice : invoiceRepository.findAllWithCustomer()) {
            if (invoice.getDirection() == InvoiceDirection.PURCHASE) {
                if (invoice.getStatus() == InvoiceStatus.CONFIRMED && invoice.getCustomer() != null) {
                    addBalance(customerBalances, invoice.getCustomer().getId(), zero(invoice.getTotal()).negate());
                }
                continue;
            }
            if (invoice.getDirection() != InvoiceDirection.SALE) continue;
            boolean included = invoice.getStatus() == InvoiceStatus.CONFIRMED
                    || (invoice.getType() == InvoiceType.SMALL_WHOLESALE
                    && invoice.getStatus() != InvoiceStatus.CANCELLED);
            if (!included) continue;

            BigDecimal total = zero(invoice.getTotal());
            if (invoice.getCustomer() == null) {
                addBalance(anonymousInvoiceBalances, invoice.getId(), total);
            } else {
                addBalance(customerBalances, invoice.getCustomer().getId(), total);
            }
            BigDecimal subtotal = zero(invoice.getSubtotal());
            BigDecimal discount = zero(invoice.getDiscount()).add(discountByInvoice.getOrDefault(invoice.getId(), BigDecimal.ZERO));
            salesBeforeDiscount = salesBeforeDiscount.add(subtotal).add(discountByInvoice.getOrDefault(invoice.getId(), BigDecimal.ZERO));
            totalDiscount = totalDiscount.add(discount);
            totalSales = totalSales.add(total);
            totalPaid = totalPaid.add(paidByInvoice.getOrDefault(invoice.getId(), BigDecimal.ZERO));
            if (invoice.getType() == InvoiceType.BIG_WHOLESALE) bigSales = bigSales.add(total);
            if (invoice.getType() == InvoiceType.MEDIUM_WHOLESALE) mediumSales = mediumSales.add(total);
            if (invoice.getType() == InvoiceType.SMALL_WHOLESALE) {
                retailSales = retailSales.add(total);
                retailCount++;
            }
            if (invoice.getCreatedAt() != null && invoice.getCreatedAt().getYear() == currentYear) {
                int month = invoice.getCreatedAt().getMonthValue() - 1;
                monthly[month] = monthly[month].add(total);
            }
        }

        for (Transaction transaction : transactionRepository.findAllByOrderByCreatedAtDesc()) {
            BigDecimal amount = zero(transaction.getAmount());
            boolean incoming = transaction.getType().isIncoming();
            if (incoming) totalReceived = totalReceived.add(amount);
            else totalDisbursed = totalDisbursed.add(amount);
            BigDecimal change = incoming ? amount.negate() : amount;
            Long customerId = transaction.getCustomer() != null
                    ? transaction.getCustomer().getId()
                    : transaction.getInvoice() != null && transaction.getInvoice().getCustomer() != null
                        ? transaction.getInvoice().getCustomer().getId() : null;
            if (customerId != null) addBalance(customerBalances, customerId, change);
            else if (transaction.getInvoice() != null && anonymousInvoiceBalances.containsKey(transaction.getInvoice().getId())) {
                addBalance(anonymousInvoiceBalances, transaction.getInvoice().getId(), change);
            }
        }

        List<com.baba.entity.StockReturnWaste> stockOperations = stockReturnWasteRepository.findAll();
        for (var operation : stockOperations) {
            BigDecimal credit = operation.getType() == StockOperationType.RETURN
                    ? zero(operation.getTotalValue())
                    : zero(operation.getSoldUnitPrice()).multiply(BigDecimal.valueOf(operation.getQuantity()));
            if (operation.getCustomer() != null) {
                addBalance(customerBalances, operation.getCustomer().getId(), credit.negate());
            } else if (operation.getInvoiceItem() != null && operation.getInvoiceItem().getInvoice() != null) {
                Long invoiceId = operation.getInvoiceItem().getInvoice().getId();
                if (anonymousInvoiceBalances.containsKey(invoiceId)) {
                    addBalance(anonymousInvoiceBalances, invoiceId, credit.negate());
                }
            }
        }
        BigDecimal totalReturns = stockOperations.stream()
                .filter(operation -> operation.getType() == StockOperationType.RETURN)
                .map(operation -> zero(operation.getTotalValue()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal stockLoss = stockOperations.stream()
                .filter(operation -> operation.getType() == StockOperationType.WASTE)
                .map(operation -> zero(operation.getTotalValue()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Map<String, Object>> monthlySales = new ArrayList<>();
        for (int i = 0; i < monthly.length; i++) {
            monthlySales.add(Map.of("month", i + 1, "value", monthly[i]));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bigCustomers", customerRepository.countByCategoryAndIsVisibleTrue(CustomerCategory.BIG_WHOLESALE));
        result.put("mediumCustomers", customerRepository.countByCategoryAndIsVisibleTrue(CustomerCategory.MEDIUM_WHOLESALE));
        result.put("retailInvoiceCount", retailCount);
        result.put("salesBeforeDiscount", salesBeforeDiscount);
        result.put("totalDiscount", totalDiscount);
        result.put("totalSales", totalSales);
        result.put("totalPaid", totalPaid);
        result.put("totalReceived", totalReceived);
        result.put("totalDisbursed", totalDisbursed);
        result.put("cashDifference", totalReceived.subtract(totalDisbursed));
        result.put("totalReturns", totalReturns);
        BigDecimal outstanding = customerBalances.values().stream()
                .map(balance -> balance.max(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
        outstanding = outstanding.add(anonymousInvoiceBalances.values().stream()
                .map(balance -> balance.max(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add));
        result.put("outstanding", outstanding);
        result.put("bigSales", bigSales);
        result.put("mediumSales", mediumSales);
        result.put("retailSales", retailSales);
        result.put("totalStockLoss", stockLoss);
        result.put("monthlySales", monthlySales);
        return result;
    }

    private BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private void addBalance(Map<Long, BigDecimal> balances, Long id, BigDecimal change) {
        balances.merge(id, change, BigDecimal::add);
    }
}
