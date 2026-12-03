package com.baba.Service;

import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceType;
import com.baba.enums.StockOperationType;
import com.baba.enums.TransactionType;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
        BigDecimal salesBeforeDiscount = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalSales = BigDecimal.ZERO;
        BigDecimal totalPaid = zero(transactionRepository.dashboardInvoicePayments(
                TransactionType.incomingTypes(), TransactionType.outgoingTypes()));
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

        BigDecimal itemDiscount = zero(invoiceItemRepository.dashboardDiscountTotal());
        for (Object[] row : invoiceRepository.dashboardSalesByType()) {
            InvoiceType type = (InvoiceType) row[0];
            BigDecimal total = zero((BigDecimal) row[2]);
            salesBeforeDiscount = salesBeforeDiscount.add(zero((BigDecimal) row[3]));
            totalDiscount = totalDiscount.add(zero((BigDecimal) row[4]));
            totalSales = totalSales.add(total);
            if (type == InvoiceType.BIG_WHOLESALE) bigSales = bigSales.add(total);
            if (type == InvoiceType.MEDIUM_WHOLESALE) mediumSales = mediumSales.add(total);
            if (type == InvoiceType.SMALL_WHOLESALE) {
                retailSales = retailSales.add(total);
                retailCount += ((Number) row[1]).longValue();
            }
        }
        salesBeforeDiscount = salesBeforeDiscount.add(itemDiscount);
        totalDiscount = totalDiscount.add(itemDiscount);
        for (Object[] row : invoiceRepository.dashboardMonthlySales(
                LocalDateTime.of(currentYear, 1, 1, 0, 0),
                LocalDateTime.of(currentYear + 1, 1, 1, 0, 0))) {
            monthly[((Number) row[0]).intValue() - 1] = zero((BigDecimal) row[1]);
        }
        for (Object[] row : invoiceRepository.dashboardCustomerInvoiceBalances()) {
            addBalance(customerBalances, ((Number) row[0]).longValue(), zero((BigDecimal) row[1]));
        }
        for (Object[] row : invoiceRepository.dashboardAnonymousInvoiceBalances()) {
            anonymousInvoiceBalances.put(((Number) row[0]).longValue(), zero((BigDecimal) row[1]));
        }

        for (Object[] row : transactionRepository.dashboardCashFlow()) {
            BigDecimal amount = zero((BigDecimal) row[1]);
            boolean incoming = ((TransactionType) row[0]).isIncoming();
            if (incoming) totalReceived = totalReceived.add(amount);
            else totalDisbursed = totalDisbursed.add(amount);
        }
        for (Object[] row : transactionRepository.dashboardCustomerBalances()) {
            BigDecimal change = ((TransactionType) row[1]).isIncoming()
                    ? zero((BigDecimal) row[2]).negate() : zero((BigDecimal) row[2]);
            addBalance(customerBalances, ((Number) row[0]).longValue(), change);
        }
        for (Object[] row : transactionRepository.dashboardAnonymousInvoiceBalances()) {
            Long invoiceId = ((Number) row[0]).longValue();
            if (anonymousInvoiceBalances.containsKey(invoiceId)) {
                BigDecimal change = ((TransactionType) row[1]).isIncoming()
                        ? zero((BigDecimal) row[2]).negate() : zero((BigDecimal) row[2]);
                addBalance(anonymousInvoiceBalances, invoiceId, change);
            }
        }
        for (Object[] row : stockReturnWasteRepository.dashboardCustomerCredits()) {
            addBalance(customerBalances, ((Number) row[0]).longValue(), zero((BigDecimal) row[1]).negate());
        }
        for (Object[] row : stockReturnWasteRepository.dashboardAnonymousInvoiceCredits()) {
            Long invoiceId = ((Number) row[0]).longValue();
            if (anonymousInvoiceBalances.containsKey(invoiceId)) {
                addBalance(anonymousInvoiceBalances, invoiceId, zero((BigDecimal) row[1]).negate());
            }
        }
        BigDecimal totalReturns = BigDecimal.ZERO;
        BigDecimal stockLoss = BigDecimal.ZERO;
        for (Object[] row : stockReturnWasteRepository.dashboardTotals()) {
            if (row[0] == StockOperationType.RETURN) totalReturns = zero((BigDecimal) row[1]);
            if (row[0] == StockOperationType.WASTE) stockLoss = zero((BigDecimal) row[1]);
        }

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
