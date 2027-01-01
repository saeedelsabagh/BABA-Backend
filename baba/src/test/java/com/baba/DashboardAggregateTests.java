package com.baba;

import com.baba.Service.DashboardSummaryService;
import com.baba.entity.Customer;
import com.baba.entity.DashboardAggregate;
import com.baba.entity.Invoice;
import com.baba.entity.InvoiceItem;
import com.baba.entity.Product;
import com.baba.entity.StockReturnWaste;
import com.baba.entity.Transaction;
import com.baba.entity.Warehouse;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.StockOperationType;
import com.baba.enums.TransactionType;
import com.baba.repository.CustomerRepository;
import com.baba.repository.DashboardAggregateRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.TransactionRepository;
import com.baba.repository.WarehouseRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dashboard aggregate table + 30s cache: numbers must stay identical to
 * the previous live computation, update after every affecting write, and
 * never drift under concurrency. Not @Transactional on purpose: the
 * dirty-marking and after-commit rebuild need real commits.
 */
@SpringBootTest
class DashboardAggregateTests {

    @Autowired DashboardSummaryService dashboard;
    @Autowired DashboardAggregateRepository aggregateRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired InvoiceRepository invoiceRepository;
    @Autowired InvoiceItemRepository invoiceItemRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired StockReturnWasteRepository returnWasteRepository;
    @Autowired ProductRepository productRepository;
    @Autowired WarehouseRepository warehouseRepository;
    @Autowired JdbcTemplate jdbc;

    private Product product;
    private Warehouse warehouse;
    private int sequence = 0;

    @BeforeEach
    void setUp() {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        "admin@test", null,
                        java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))));
        clean();
        product = new Product();
        product.setName("Dashboard product");
        product = productRepository.saveAndFlush(product);
        warehouse = new Warehouse();
        warehouse.setName("Dashboard warehouse");
        warehouse = warehouseRepository.saveAndFlush(warehouse);
        dashboard.invalidateCache();
    }

    @AfterEach
    void tearDown() {
        clean();
        dashboard.invalidateCache();
    }

    private void clean() {
        returnWasteRepository.deleteAll();
        transactionRepository.deleteAll();
        invoiceItemRepository.deleteAll();
        invoiceRepository.deleteAll();
        customerRepository.deleteAll();
        aggregateRepository.deleteAll();
        productRepository.deleteAll();
        warehouseRepository.deleteAll();
    }

    private Customer customer(String name, CustomerCategory category, boolean adminOnly) {
        Customer customer = new Customer();
        customer.setName(name);
        customer.setCategory(category);
        customer.setVisible(true);
        customer.setAdminOnly(adminOnly);
        return customerRepository.saveAndFlush(customer);
    }

    private Invoice invoice(Customer customer, InvoiceType type, InvoiceDirection direction,
                            InvoiceStatus status, String subtotal, String discount, String total,
                            LocalDateTime createdAt) {
        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber("DASH-" + (++sequence));
        invoice.setCustomer(customer);
        invoice.setType(type);
        invoice.setDirection(direction);
        invoice.setStatus(status);
        invoice.setSubtotal(new BigDecimal(subtotal));
        invoice.setDiscount(new BigDecimal(discount));
        invoice.setTotal(new BigDecimal(total));
        invoice.setCreatedAt(createdAt);
        return invoiceRepository.saveAndFlush(invoice);
    }

    private InvoiceItem item(Invoice invoice, String discount) {
        InvoiceItem item = new InvoiceItem();
        item.setInvoice(invoice);
        item.setProduct(product);
        item.setProductName(product.getName());
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(new BigDecimal("100"));
        item.setDiscount(new BigDecimal(discount));
        item.setLineTotal(new BigDecimal("100"));
        item.setActive(true);
        return invoiceItemRepository.saveAndFlush(item);
    }

    private Transaction transaction(Customer customer, Invoice invoice, TransactionType type, String amount) {
        Transaction transaction = new Transaction();
        transaction.setCustomer(customer);
        transaction.setInvoice(invoice);
        transaction.setType(type);
        transaction.setAmount(new BigDecimal(amount));
        return transactionRepository.saveAndFlush(transaction);
    }

    private StockReturnWaste operation(StockOperationType type, Customer customer, InvoiceItem item,
                                       String totalValue, String soldUnitPrice, String quantity) {
        StockReturnWaste operation = new StockReturnWaste();
        operation.setOperationNumber("DASH-OP-" + (++sequence));
        operation.setType(type);
        operation.setProduct(product);
        operation.setWarehouse(warehouse);
        operation.setCustomer(customer);
        operation.setInvoiceItem(item);
        operation.setQuantity(new BigDecimal(quantity));
        operation.setOperationDate(LocalDate.now());
        operation.setUnitCost(new BigDecimal("5"));
        operation.setTotalValue(new BigDecimal(totalValue));
        operation.setSoldUnitPrice(new BigDecimal(soldUnitPrice));
        return returnWasteRepository.saveAndFlush(operation);
    }

    private void assertMoney(Map<String, Object> summary, String key, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) summary.get(key)),
                key + " expected " + expected + " but was " + summary.get(key));
    }

    @SuppressWarnings("unchecked")
    private void assertSummariesEqual(Map<String, Object> a, Map<String, Object> b) {
        assertEquals(a.keySet(), b.keySet());
        for (String key : a.keySet()) {
            if (key.equals("monthlySales")) {
                List<Map<String, Object>> am = (List<Map<String, Object>>) a.get(key);
                List<Map<String, Object>> bm = (List<Map<String, Object>>) b.get(key);
                assertEquals(12, am.size());
                for (int i = 0; i < 12; i++) {
                    assertEquals(am.get(i).get("month"), bm.get(i).get("month"));
                    assertEquals(0, ((BigDecimal) am.get(i).get("value"))
                            .compareTo((BigDecimal) bm.get(i).get("value")), "month " + (i + 1));
                }
            } else if (a.get(key) instanceof BigDecimal av) {
                assertEquals(0, av.compareTo((BigDecimal) b.get(key)), key);
            } else {
                assertEquals(((Number) a.get(key)).longValue(), ((Number) b.get(key)).longValue(), key);
            }
        }
    }

    private void awaitCleanAggregate() throws Exception {
        for (int i = 0; i < 100; i++) {
            DashboardAggregate aggregate = aggregateRepository.findById(1L).orElse(null);
            if (aggregate != null && !aggregate.isDirty()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("aggregate stayed dirty");
    }

    @Test
    void aggregateMatchesLiveComputationOnDiverseData() throws Exception {
        int year = com.baba.time.CairoTime.currentYear();
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE, false);
        Customer medium = customer("Medium", CustomerCategory.MEDIUM_WHOLESALE, false);
        Customer hidden = customer("Private", CustomerCategory.BIG_WHOLESALE, true);

        Invoice bigInvoice = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "1000", "100", "900", LocalDateTime.of(year, 1, 15, 10, 0));
        item(bigInvoice, "25");
        invoice(medium, InvoiceType.MEDIUM_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "500", "0", "500", LocalDateTime.of(year, 12, 15, 10, 0));
        Invoice retail = invoice(null, InvoiceType.SMALL_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.DRAFT, "200", "20", "180", LocalDateTime.of(year, 12, 16, 10, 0));
        InvoiceItem retailItem = item(retail, "5");
        invoice(hidden, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "300", "0", "300", LocalDateTime.of(year, 6, 15, 10, 0));
        // Last year: counts in totals, not in monthlySales.
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "700", "0", "700", LocalDateTime.of(year - 1, 3, 15, 10, 0));
        // Cancelled and purchase invoices.
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CANCELLED, "9999", "0", "9999", LocalDateTime.of(year, 2, 15, 10, 0));
        Invoice purchase = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.PURCHASE,
                InvoiceStatus.CONFIRMED, "400", "0", "400", LocalDateTime.of(year, 4, 15, 10, 0));

        transaction(big, bigInvoice, TransactionType.CUSTOMER_PAYMENT, "400");
        transaction(null, retail, TransactionType.CUSTOMER_PAYMENT, "50");
        transaction(big, purchase, TransactionType.SUPPLIER_PAYMENT, "150");
        transaction(null, null, TransactionType.EXPENSE, "70");
        // Overpay medium customer: negative balance must not offset outstanding.
        transaction(medium, null, TransactionType.CUSTOMER_PAYMENT, "800");

        operation(StockOperationType.RETURN, big, null, "60", "0", "1");
        operation(StockOperationType.WASTE, null, retailItem, "30", "12", "2");

        Map<String, Object> summary = dashboard.getSummary();
        awaitCleanAggregate();

        assertMoney(summary, "totalSales", "2580");
        assertMoney(summary, "salesBeforeDiscount", "2730");
        assertMoney(summary, "totalDiscount", "150");
        assertMoney(summary, "bigSales", "1900");
        assertMoney(summary, "mediumSales", "500");
        assertMoney(summary, "retailSales", "180");
        assertEquals(1L, ((Number) summary.get("retailInvoiceCount")).longValue());
        assertEquals(2L, ((Number) summary.get("bigCustomers")).longValue());
        assertEquals(1L, ((Number) summary.get("mediumCustomers")).longValue());
        assertMoney(summary, "totalReturns", "60");
        assertMoney(summary, "totalStockLoss", "30");
        assertMoney(summary, "totalReceived", "1250");
        assertMoney(summary, "totalDisbursed", "220");
        assertMoney(summary, "cashDifference", "1030");

        // Stored row serves the same numbers without recomputation:
        // corrupt the stored value, drop the cache, and the read must
        // return the stored (corrupted) value, proving table reads.
        jdbc.update("UPDATE dashboard_aggregate SET total_sales = 424242 WHERE id = 1");
        dashboard.invalidateCache();
        assertMoney(dashboard.getSummary(), "totalSales", "424242");

        // Full rebuild restores exact numbers, identical to before.
        Map<String, Object> rebuilt = dashboard.rebuild();
        assertSummariesEqual(summary, rebuilt);
        dashboard.invalidateCache();
        assertSummariesEqual(summary, dashboard.getSummary());
    }

    @Test
    void aggregateUpdatesAfterEveryAffectingOperation() throws Exception {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE, false);
        Invoice invoice = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "1000", "0", "1000", LocalDateTime.now());
        assertMoney(dashboard.getSummary(), "totalSales", "1000");
        awaitCleanAggregate();

        // Edit
        invoice.setTotal(new BigDecimal("1200"));
        invoice.setSubtotal(new BigDecimal("1200"));
        invoiceRepository.saveAndFlush(invoice);
        assertMoney(dashboard.getSummary(), "totalSales", "1200");

        // Payment transaction
        transaction(big, invoice, TransactionType.CUSTOMER_PAYMENT, "200");
        Map<String, Object> afterPayment = dashboard.getSummary();
        assertMoney(afterPayment, "totalReceived", "200");
        assertMoney(afterPayment, "outstanding", "1000");

        // Return
        operation(StockOperationType.RETURN, big, null, "100", "0", "1");
        Map<String, Object> afterReturn = dashboard.getSummary();
        assertMoney(afterReturn, "totalReturns", "100");
        assertMoney(afterReturn, "outstanding", "900");

        // Waste
        operation(StockOperationType.WASTE, null, null, "40", "0", "1");
        assertMoney(dashboard.getSummary(), "totalStockLoss", "40");

        // Customer category change
        big.setCategory(CustomerCategory.MEDIUM_WHOLESALE);
        customerRepository.saveAndFlush(big);
        Map<String, Object> afterCategory = dashboard.getSummary();
        assertEquals(0L, ((Number) afterCategory.get("bigCustomers")).longValue());
        assertEquals(1L, ((Number) afterCategory.get("mediumCustomers")).longValue());

        // Cancel invoice
        invoice.setStatus(InvoiceStatus.CANCELLED);
        invoiceRepository.saveAndFlush(invoice);
        assertMoney(dashboard.getSummary(), "totalSales", "0");

        // Delete return + transaction + invoice
        returnWasteRepository.deleteAll();
        transactionRepository.deleteAll();
        invoiceRepository.delete(invoice);
        Map<String, Object> afterDelete = dashboard.getSummary();
        assertMoney(afterDelete, "totalSales", "0");
        assertMoney(afterDelete, "totalReturns", "0");
        assertMoney(afterDelete, "totalReceived", "0");
        awaitCleanAggregate();
        assertSummariesEqual(afterDelete, dashboard.rebuild());
    }

    @Test
    void cacheServesForThirtySecondsAndInvalidatesOnWrite() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE, false);
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "100", "0", "100", LocalDateTime.now());
        assertMoney(dashboard.getSummary(), "totalSales", "100");

        // Change the stored row behind the cache's back: cached answer wins.
        jdbc.update("UPDATE dashboard_aggregate SET total_sales = 555 WHERE id = 1");
        assertMoney(dashboard.getSummary(), "totalSales", "100");

        // An affecting write invalidates the cache and rebuilds.
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "50", "0", "50", LocalDateTime.now());
        assertMoney(dashboard.getSummary(), "totalSales", "150");
    }

    @Test
    void rebuildBackfillsMissingAggregateRow() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE, false);
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "321", "0", "321", LocalDateTime.now());
        aggregateRepository.deleteAll();
        dashboard.invalidateCache();
        assertMoney(dashboard.getSummary(), "totalSales", "321");
        DashboardAggregate aggregate = aggregateRepository.findById(1L).orElse(null);
        assertNotNull(aggregate);
        assertFalse(aggregate.isDirty());
        assertEquals(com.baba.time.CairoTime.currentYear(), aggregate.getMonthlyYear());
    }

    @Test
    void concurrentWritesAndReadsDoNotDrift() throws Exception {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE, false);
        int writers = 8;
        int perWriter = 10;
        ExecutorService pool = Executors.newFixedThreadPool(writers + 2);
        try {
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (int w = 0; w < writers; w++) {
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < perWriter; i++) {
                        transaction(big, null, TransactionType.CUSTOMER_PAYMENT, "10");
                    }
                    return null;
                }));
            }
            for (int r = 0; r < 2; r++) {
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < 30; i++) {
                        dashboard.getSummary();
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        awaitCleanAggregate();
        Map<String, Object> summary = dashboard.getSummary();
        assertMoney(summary, "totalReceived", String.valueOf(writers * perWriter * 10));
        assertSummariesEqual(summary, dashboard.rebuild());
    }
}
