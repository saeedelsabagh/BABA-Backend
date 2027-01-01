package com.baba;

import com.baba.Service.CustomerService;
import com.baba.Service.DashboardSummaryService;
import com.baba.Service.InvoiceService;
import com.baba.Service.TransactionService;
import com.baba.dto.CustomerDTO;
import com.baba.entity.Customer;
import com.baba.entity.DashboardAggregate;
import com.baba.entity.InventoryMovement;
import com.baba.entity.Invoice;
import com.baba.entity.InvoiceItem;
import com.baba.entity.Product;
import com.baba.entity.Receipt;
import com.baba.entity.StockReturnWaste;
import com.baba.entity.Transaction;
import com.baba.entity.Warehouse;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.MovementType;
import com.baba.enums.StockOperationType;
import com.baba.enums.TransactionType;
import com.baba.repository.CustomerRepository;
import com.baba.repository.DashboardAggregateRepository;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.ProductRepository;
import com.baba.repository.ReceiptRepository;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.TransactionRepository;
import com.baba.repository.WarehouseRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Edge cases for the dashboard aggregate + 30s cache: every write path,
 * rollback, nulls, fractions, year boundaries, missing table/row,
 * cache expiry, non-affecting writes, and long random operation
 * sequences compared against a full rebuild (the live computation).
 * Not @Transactional: dirty-marking needs real commits.
 */
@SpringBootTest
class DashboardAggregateEdgeTests {

    @Autowired DashboardSummaryService dashboard;
    @Autowired DashboardAggregateRepository aggregateRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired InvoiceRepository invoiceRepository;
    @Autowired InvoiceItemRepository invoiceItemRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired StockReturnWasteRepository returnWasteRepository;
    @Autowired ProductRepository productRepository;
    @Autowired WarehouseRepository warehouseRepository;
    @Autowired InventoryMovementRepository movementRepository;
    @Autowired ReceiptRepository receiptRepository;
    @Autowired CustomerService customerService;
    @Autowired InvoiceService invoiceService;
    @Autowired TransactionService transactionService;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private Product product;
    private Warehouse warehouse;
    private int sequence = 0;

    @BeforeEach
    void setUp() {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        "admin@test", null,
                        List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))));
        clean();
        product = new Product();
        product.setName("Edge product");
        product = productRepository.saveAndFlush(product);
        warehouse = new Warehouse();
        warehouse.setName("Edge warehouse");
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
        receiptRepository.deleteAll();
        movementRepository.deleteAll();
        invoiceItemRepository.deleteAll();
        invoiceRepository.deleteAll();
        customerRepository.deleteAll();
        aggregateRepository.deleteAll();
        productRepository.deleteAll();
        warehouseRepository.deleteAll();
    }

    private Customer customer(String name, CustomerCategory category) {
        Customer customer = new Customer();
        customer.setName(name);
        customer.setCategory(category);
        customer.setVisible(true);
        return customerRepository.saveAndFlush(customer);
    }

    private Invoice invoice(Customer customer, InvoiceType type, InvoiceDirection direction,
                            InvoiceStatus status, String subtotal, String discount, String total,
                            LocalDateTime createdAt) {
        Invoice invoice = new Invoice();
        invoice.setInvoiceNumber("EDGE-" + (++sequence));
        invoice.setCustomer(customer);
        invoice.setType(type);
        invoice.setDirection(direction);
        invoice.setStatus(status);
        invoice.setSubtotal(subtotal == null ? null : new BigDecimal(subtotal));
        invoice.setDiscount(discount == null ? null : new BigDecimal(discount));
        invoice.setTotal(total == null ? null : new BigDecimal(total));
        invoice.setCreatedAt(createdAt);
        return invoiceRepository.saveAndFlush(invoice);
    }

    private InvoiceItem item(Invoice invoice, String discount, boolean active) {
        InvoiceItem item = new InvoiceItem();
        item.setInvoice(invoice);
        item.setProduct(product);
        item.setProductName(product.getName());
        item.setQuantity(new BigDecimal("0.25"));
        item.setUnitPrice(new BigDecimal("40"));
        item.setDiscount(discount == null ? null : new BigDecimal(discount));
        item.setLineTotal(new BigDecimal("10"));
        item.setActive(active);
        return invoiceItemRepository.saveAndFlush(item);
    }

    private Transaction transaction(Customer customer, Invoice invoice, TransactionType type, String amount) {
        Transaction transaction = new Transaction();
        transaction.setCustomer(customer);
        transaction.setInvoice(invoice);
        transaction.setType(type);
        transaction.setAmount(amount == null ? null : new BigDecimal(amount));
        return transactionRepository.saveAndFlush(transaction);
    }

    private StockReturnWaste operation(StockOperationType type, Customer customer, InvoiceItem item,
                                       String totalValue, String soldUnitPrice, String quantity) {
        StockReturnWaste operation = new StockReturnWaste();
        operation.setOperationNumber("EDGE-OP-" + (++sequence));
        operation.setType(type);
        operation.setProduct(product);
        operation.setWarehouse(warehouse);
        operation.setCustomer(customer);
        operation.setInvoiceItem(item);
        operation.setQuantity(new BigDecimal(quantity));
        operation.setOperationDate(LocalDate.now());
        operation.setUnitCost(new BigDecimal("5"));
        operation.setTotalValue(totalValue == null ? null : new BigDecimal(totalValue));
        operation.setSoldUnitPrice(soldUnitPrice == null ? null : new BigDecimal(soldUnitPrice));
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
                    assertEquals(0, ((BigDecimal) am.get(i).get("value"))
                            .compareTo((BigDecimal) bm.get(i).get("value")),
                            "month " + (i + 1) + " " + am.get(i).get("value") + " vs " + bm.get(i).get("value"));
                }
            } else if (a.get(key) instanceof BigDecimal av) {
                assertEquals(0, av.compareTo((BigDecimal) b.get(key)),
                        key + " " + av + " vs " + b.get(key));
            } else {
                assertEquals(((Number) a.get(key)).longValue(), ((Number) b.get(key)).longValue(), key);
            }
        }
    }

    /** Served numbers must always equal a full rebuild from source tables. */
    private Map<String, Object> assertMatchesRebuild() {
        Map<String, Object> served = dashboard.getSummary();
        assertSummariesEqual(served, dashboard.rebuild());
        dashboard.invalidateCache();
        assertSummariesEqual(served, dashboard.getSummary());
        return served;
    }

    private void awaitCleanAggregate() throws Exception {
        for (int i = 0; i < 200; i++) {
            DashboardAggregate aggregate = aggregateRepository.findById(1L).orElse(null);
            if (aggregate != null && !aggregate.isDirty()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("aggregate stayed dirty");
    }

    @Test
    void emptyDatabaseAndDeleteAllGiveZeros() {
        Map<String, Object> summary = assertMatchesRebuild();
        for (String key : List.of("salesBeforeDiscount", "totalDiscount", "totalSales", "totalPaid",
                "totalReceived", "totalDisbursed", "cashDifference", "totalReturns", "outstanding",
                "bigSales", "mediumSales", "retailSales", "totalStockLoss")) {
            assertMoney(summary, key, "0");
        }
        assertEquals(0L, ((Number) summary.get("bigCustomers")).longValue());
        assertEquals(0L, ((Number) summary.get("retailInvoiceCount")).longValue());

        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        Invoice invoice = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "500", "0", "500", LocalDateTime.now());
        transaction(big, invoice, TransactionType.CUSTOMER_PAYMENT, "500");
        assertMoney(dashboard.getSummary(), "totalSales", "500");

        clean();
        product = new Product();
        product.setName("Edge product");
        product = productRepository.saveAndFlush(product);
        warehouse = new Warehouse();
        warehouse.setName("Edge warehouse");
        warehouse = warehouseRepository.saveAndFlush(warehouse);
        Map<String, Object> afterDeleteAll = assertMatchesRebuild();
        assertMoney(afterDeleteAll, "totalSales", "0");
        assertMoney(afterDeleteAll, "totalReceived", "0");
        assertMoney(afterDeleteAll, "outstanding", "0");
    }

    @Test
    void everyInvoiceTypeStatusAndDirectionTransition() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        int year = com.baba.time.CairoTime.currentYear();
        // Draft wholesale: excluded until confirmed.
        Invoice draft = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.DRAFT, "1000", "100", "900", LocalDateTime.of(year, 3, 1, 0, 0));
        assertMoney(assertMatchesRebuild(), "totalSales", "0");
        invoiceService.confirmInvoice(draft.getId());
        assertMoney(assertMatchesRebuild(), "totalSales", "900");
        // Confirm again: idempotent, numbers unchanged.
        invoiceService.confirmInvoice(draft.getId());
        assertMoney(assertMatchesRebuild(), "totalSales", "900");
        // Cancel, then delete the cancelled invoice.
        invoiceService.cancelInvoice(draft.getId());
        assertMoney(assertMatchesRebuild(), "totalSales", "0");
        invoiceService.deleteInvoice(draft.getId());
        assertMoney(assertMatchesRebuild(), "totalSales", "0");

        // Draft retail counts (small wholesale non-cancelled), purchase does not count as sales.
        Invoice retailDraft = invoice(null, InvoiceType.SMALL_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.DRAFT, "200", "0", "200", LocalDateTime.now());
        invoice(big, InvoiceType.MEDIUM_WHOLESALE, InvoiceDirection.PURCHASE,
                InvoiceStatus.CONFIRMED, "700", "0", "700", LocalDateTime.now());
        Map<String, Object> summary = assertMatchesRebuild();
        assertMoney(summary, "totalSales", "200");
        assertMoney(summary, "retailSales", "200");
        assertEquals(1L, ((Number) summary.get("retailInvoiceCount")).longValue());
        // Purchase balance is negative for the supplier: not outstanding.
        assertMoney(summary, "outstanding", "200");

        // Edit type/direction/status/total directly.
        retailDraft.setType(InvoiceType.MEDIUM_WHOLESALE);
        retailDraft.setStatus(InvoiceStatus.CONFIRMED);
        retailDraft.setTotal(new BigDecimal("250"));
        retailDraft.setSubtotal(new BigDecimal("250"));
        invoiceRepository.saveAndFlush(retailDraft);
        summary = assertMatchesRebuild();
        assertMoney(summary, "mediumSales", "250");
        assertMoney(summary, "retailSales", "0");
        assertEquals(0L, ((Number) summary.get("retailInvoiceCount")).longValue());
    }

    @Test
    void invoiceItemDiscountEditDeactivateAndDelete() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        Invoice invoice = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "1000", "50", "950", LocalDateTime.now());
        InvoiceItem active = item(invoice, "30", true);
        item(invoice, "999", false); // inactive: discount ignored
        Map<String, Object> summary = assertMatchesRebuild();
        assertMoney(summary, "totalDiscount", "80");
        assertMoney(summary, "salesBeforeDiscount", "1030");

        active.setDiscount(new BigDecimal("10.1234567891"));
        invoiceItemRepository.saveAndFlush(active);
        assertMoney(assertMatchesRebuild(), "totalDiscount", "60.1234567891");

        active.setActive(false);
        invoiceItemRepository.saveAndFlush(active);
        assertMoney(assertMatchesRebuild(), "totalDiscount", "50");

        invoiceItemRepository.delete(active);
        assertMoney(assertMatchesRebuild(), "totalDiscount", "50");
    }

    @Test
    void everyTransactionTypeEditAndDelete() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        Invoice invoice = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "1000", "0", "1000", LocalDateTime.now());
        List<Transaction> created = new ArrayList<>();
        for (TransactionType type : TransactionType.values()) {
            created.add(transaction(big, invoice, type, "10"));
        }
        Map<String, Object> summary = assertMatchesRebuild();
        // Incoming: INCOME, CUSTOMER_PAYMENT, SUPPLIER_REFUND, CUSTOMER_ADVANCE.
        assertMoney(summary, "totalReceived", "40");
        assertMoney(summary, "totalDisbursed", "40");
        assertMoney(summary, "cashDifference", "0");

        // Edit amount, type, customer and invoice links.
        Transaction first = created.get(0);
        first.setAmount(new BigDecimal("-25.5"));
        first.setType(TransactionType.EXPENSE);
        first.setCustomer(null);
        first.setInvoice(null);
        transactionRepository.saveAndFlush(first);
        assertMatchesRebuild();

        // Service-level delete and bulk deleteAll.
        transactionService.deleteElectronicTransaction(created.get(1).getId());
        assertMatchesRebuild();
        transactionRepository.deleteAll();
        summary = assertMatchesRebuild();
        assertMoney(summary, "totalReceived", "0");
        assertMoney(summary, "totalDisbursed", "0");
        assertMoney(summary, "outstanding", "1000");
    }

    @Test
    void returnsWasteEditTypeChangeAndBulkDelete() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        Invoice invoice = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "1000", "0", "1000", LocalDateTime.now());
        InvoiceItem item = item(invoice, "0", true);
        StockReturnWaste ret = operation(StockOperationType.RETURN, big, item, "100", "0", "1");
        StockReturnWaste waste = operation(StockOperationType.WASTE, null, item, "40", "30", "2");
        Map<String, Object> summary = assertMatchesRebuild();
        assertMoney(summary, "totalReturns", "100");
        assertMoney(summary, "totalStockLoss", "40");
        // Outstanding: 1000 - 100 return credit (customer) ; waste credit
        // belongs to the invoice's customer via the item? No: anonymous
        // credits only apply to customer-less invoices, so waste here
        // does not reduce this customer's outstanding.
        assertMoney(summary, "outstanding", "900");

        ret.setType(StockOperationType.WASTE);
        ret.setTotalValue(new BigDecimal("15"));
        returnWasteRepository.saveAndFlush(ret);
        summary = assertMatchesRebuild();
        assertMoney(summary, "totalReturns", "0");
        assertMoney(summary, "totalStockLoss", "55");

        returnWasteRepository.deleteAll(List.of(ret, waste));
        summary = assertMatchesRebuild();
        assertMoney(summary, "totalStockLoss", "0");
        assertMoney(summary, "outstanding", "1000");
    }

    @Test
    void customerHideRestoreCategoryAndAdminOnly() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        Customer medium = customer("Medium", CustomerCategory.MEDIUM_WHOLESALE);
        Customer small = customer("Small", CustomerCategory.SMALL_WHOLESALE);
        Customer privateBig = customer("Private", CustomerCategory.BIG_WHOLESALE);
        privateBig.setAdminOnly(true);
        customerRepository.saveAndFlush(privateBig);
        Invoice privateInvoice = invoice(privateBig, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "300", "0", "300", LocalDateTime.now());
        item(privateInvoice, "20", true);
        transaction(privateBig, privateInvoice, TransactionType.CUSTOMER_PAYMENT, "100");

        Map<String, Object> summary = assertMatchesRebuild();
        assertEquals(2L, ((Number) summary.get("bigCustomers")).longValue());
        assertEquals(1L, ((Number) summary.get("mediumCustomers")).longValue());
        assertMoney(summary, "totalSales", "300");
        assertMoney(summary, "outstanding", "200");

        // Hide (service delete) and restore.
        customerService.delete(big.getId());
        assertEquals(1L, ((Number) assertMatchesRebuild().get("bigCustomers")).longValue());
        customerService.restore(big.getId());
        assertEquals(2L, ((Number) assertMatchesRebuild().get("bigCustomers")).longValue());

        // Category change through the service, and hard delete.
        CustomerDTO dto = new CustomerDTO();
        dto.setName("Medium");
        dto.setCategory(CustomerCategory.BIG_WHOLESALE);
        customerService.update(medium.getId(), dto);
        summary = assertMatchesRebuild();
        assertEquals(3L, ((Number) summary.get("bigCustomers")).longValue());
        assertEquals(0L, ((Number) summary.get("mediumCustomers")).longValue());
        customerRepository.delete(small);
        assertMatchesRebuild();
    }

    @Test
    void nonAffectingWritesDoNotDirtyOrChangeNumbers() throws Exception {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        Invoice invoice = invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "100", "0", "100", LocalDateTime.now());
        assertMoney(dashboard.getSummary(), "totalSales", "100");
        awaitCleanAggregate();
        long generation = aggregateRepository.findById(1L).orElseThrow().getGeneration();

        Product other = new Product();
        other.setName("Other");
        other = productRepository.saveAndFlush(other);
        other.setName("Other renamed");
        productRepository.saveAndFlush(other);
        Warehouse otherWarehouse = new Warehouse();
        otherWarehouse.setName("Other warehouse");
        otherWarehouse = warehouseRepository.saveAndFlush(otherWarehouse);
        InventoryMovement movement = new InventoryMovement();
        movement.setProduct(other);
        movement.setWarehouse(otherWarehouse);
        movement.setType(MovementType.IN);
        movement.setQuantity(new BigDecimal("5"));
        movementRepository.saveAndFlush(movement);
        Receipt receipt = new Receipt();
        receipt.setReceiptNumber("R-1");
        receipt.setCustomer(big);
        receipt.setInvoice(invoice);
        receipt.setAmount(new BigDecimal("999"));
        receiptRepository.saveAndFlush(receipt);
        movementRepository.delete(movement);
        productRepository.delete(other);

        Thread.sleep(1200); // let any wrongly scheduled rebuild run
        DashboardAggregate aggregate = aggregateRepository.findById(1L).orElseThrow();
        assertFalse(aggregate.isDirty());
        assertEquals(generation, aggregate.getGeneration());
        assertMoney(dashboard.getSummary(), "totalSales", "100");
    }

    @Test
    void rollbackLeavesNumbersAndAggregateUntouched() throws Exception {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "100", "0", "100", LocalDateTime.now());
        assertMoney(dashboard.getSummary(), "totalSales", "100");
        awaitCleanAggregate();
        long generation = aggregateRepository.findById(1L).orElseThrow().getGeneration();

        TransactionTemplate template = new TransactionTemplate(transactionManager);
        assertThrows(RuntimeException.class, () -> template.execute(status -> {
            Invoice ghost = new Invoice();
            ghost.setInvoiceNumber("GHOST");
            ghost.setCustomer(big);
            ghost.setType(InvoiceType.BIG_WHOLESALE);
            ghost.setDirection(InvoiceDirection.SALE);
            ghost.setStatus(InvoiceStatus.CONFIRMED);
            ghost.setSubtotal(new BigDecimal("9999"));
            ghost.setDiscount(BigDecimal.ZERO);
            ghost.setTotal(new BigDecimal("9999"));
            ghost.setCreatedAt(LocalDateTime.now());
            invoiceRepository.saveAndFlush(ghost);
            throw new RuntimeException("boom");
        }));

        Thread.sleep(1200); // background rebuild after rollback must be a no-op
        DashboardAggregate aggregate = aggregateRepository.findById(1L).orElseThrow();
        assertFalse(aggregate.isDirty());
        assertEquals(generation, aggregate.getGeneration());
        assertMoney(assertMatchesRebuild(), "totalSales", "100");
    }

    @Test
    void nullFieldsFractionsAndNegativeAmounts() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        // Null type/status/direction/amounts (no-validation system).
        Invoice nullish = invoice(big, null, null, null, "0", "0", "0", null);
        item(nullish, "0", true);
        transaction(big, nullish, null, "12.3456789012");
        transaction(big, null, TransactionType.CUSTOMER_PAYMENT, "0");
        operation(StockOperationType.RETURN, big, null, "0", "0", "0.0000123");
        // Fractional many-decimal and negative sale.
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "10.1234567891", "0.0000000001", "10.1234567890", LocalDateTime.now());
        invoice(null, InvoiceType.SMALL_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "-5.5", "0", "-5.5", LocalDateTime.now());
        Map<String, Object> summary = assertMatchesRebuild();
        assertMoney(summary, "totalSales", "4.6234567890");
        // Null-type transaction counts as outgoing.
        assertMoney(summary, "totalDisbursed", "12.3456789012");
        assertMoney(summary, "totalReceived", "0");
    }

    @Test
    void yearAndMonthBoundaries() {
        int year = com.baba.time.CairoTime.currentYear();
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "1", "0", "1", LocalDateTime.of(year, 1, 1, 0, 0));
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "2", "0", "2", LocalDateTime.of(year, 12, 31, 23, 59, 59));
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "4", "0", "4", LocalDateTime.of(year - 1, 12, 31, 23, 59, 59));
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "8", "0", "8", LocalDateTime.of(year + 1, 1, 1, 0, 0));
        Map<String, Object> summary = assertMatchesRebuild();
        assertMoney(summary, "totalSales", "15");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> monthly = (List<Map<String, Object>>) summary.get("monthlySales");
        assertEquals(0, new BigDecimal("1").compareTo((BigDecimal) monthly.get(0).get("value")));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) monthly.get(11).get("value")));
        for (int i = 1; i < 11; i++) {
            assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) monthly.get(i).get("value")));
        }

        // Stale stored year triggers a rebuild on read.
        jdbc.update("UPDATE dashboard_aggregate SET monthly_year = ?, monthly_1 = 777 WHERE id = 1", year - 1);
        dashboard.invalidateCache();
        Map<String, Object> healed = dashboard.getSummary();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> healedMonthly = (List<Map<String, Object>>) healed.get("monthlySales");
        assertEquals(0, new BigDecimal("1").compareTo((BigDecimal) healedMonthly.get(0).get("value")));
        assertEquals(year, aggregateRepository.findById(1L).orElseThrow().getMonthlyYear());
    }


    @Test
    void cairoMonthAndYearBoundaries() {
        int year = com.baba.time.CairoTime.currentYear();
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        // Stored invoice timestamps are Cairo wall time. Just after
        // midnight Cairo on Jan 1 belongs to January of the new year
        // even though it is still Dec 31 in UTC; just before midnight
        // Cairo on Dec 31 belongs to December of the same year.
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "10", "0", "10", LocalDateTime.of(year, 1, 1, 0, 30));
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "20", "0", "20", LocalDateTime.of(year, 12, 31, 23, 30));
        // Ordinary month boundary: Jan 31 late evening vs Feb 1 early.
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "40", "0", "40", LocalDateTime.of(year, 1, 31, 23, 30));
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "80", "0", "80", LocalDateTime.of(year, 2, 1, 0, 30));
        // Previous Cairo year: in totals, not in monthlySales.
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE, InvoiceStatus.CONFIRMED,
                "160", "0", "160", LocalDateTime.of(year - 1, 12, 31, 23, 30));
        Map<String, Object> summary = assertMatchesRebuild();
        assertMoney(summary, "totalSales", "310");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> monthly = (List<Map<String, Object>>) summary.get("monthlySales");
        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) monthly.get(0).get("value")));
        assertEquals(0, new BigDecimal("80").compareTo((BigDecimal) monthly.get(1).get("value")));
        assertEquals(0, new BigDecimal("20").compareTo((BigDecimal) monthly.get(11).get("value")));
        assertEquals(year, aggregateRepository.findById(1L).orElseThrow().getMonthlyYear());
    }

    @Test
    void cairoZoneDstAndDefaultInvoiceTimestamp() {
        // Egypt: UTC+2 in winter, UTC+3 during daylight saving.
        java.time.ZoneId cairo = com.baba.time.CairoTime.ZONE;
        assertEquals(java.time.ZoneOffset.ofHours(2),
                cairo.getRules().getOffset(LocalDateTime.of(2027, 1, 15, 12, 0)));
        assertEquals(java.time.ZoneOffset.ofHours(3),
                cairo.getRules().getOffset(LocalDateTime.of(2027, 7, 15, 12, 0)));
        // A new invoice defaults to Cairo wall time regardless of the
        // server/default timezone.
        LocalDateTime before = com.baba.time.CairoTime.now().minusMinutes(2);
        Invoice fresh = new Invoice();
        LocalDateTime after = com.baba.time.CairoTime.now().plusMinutes(2);
        assertFalse(fresh.getCreatedAt().isBefore(before));
        assertFalse(fresh.getCreatedAt().isAfter(after));
        assertEquals(com.baba.time.CairoTime.currentYear(),
                com.baba.time.CairoTime.today().getYear());
    }

    @Test
    void dirtyRowAtStartupIsRebuiltByInitialize() throws Exception {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "321", "0", "321", LocalDateTime.now());
        assertMoney(dashboard.getSummary(), "totalSales", "321");
        awaitCleanAggregate();
        // Simulate a write that marked dirty just before a restart, with
        // the stored numbers now stale.
        jdbc.update("UPDATE dashboard_aggregate SET dirty = 1, total_sales = 1 WHERE id = 1");
        dashboard.invalidateCache();
        dashboard.initializeAggregate();
        awaitCleanAggregate();
        assertMoney(dashboard.getSummary(), "totalSales", "321");
    }

    @Test
    void missingAggregateTableFallsBackToLiveAndRecovers() {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "100", "0", "100", LocalDateTime.now());
        assertMoney(dashboard.getSummary(), "totalSales", "100");
        jdbc.execute("DROP TABLE dashboard_aggregate");
        try {
            dashboard.invalidateCache();
            assertMoney(dashboard.getSummary(), "totalSales", "100");
            // Writes still work and are reflected live.
            invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                    InvoiceStatus.CONFIRMED, "50", "0", "50", LocalDateTime.now());
            assertMoney(dashboard.getSummary(), "totalSales", "150");
        } finally {
            jdbc.execute("CREATE TABLE dashboard_aggregate ("
                    + "id BIGINT NOT NULL, dirty BOOLEAN NOT NULL, generation BIGINT NOT NULL,"
                    + "monthly_year INT NOT NULL, updated_at TIMESTAMP,"
                    + "big_customers BIGINT NOT NULL, medium_customers BIGINT NOT NULL,"
                    + "retail_invoice_count BIGINT NOT NULL,"
                    + "sales_before_discount DECIMAL(30,10) NOT NULL, total_discount DECIMAL(30,10) NOT NULL,"
                    + "total_sales DECIMAL(30,10) NOT NULL, total_paid DECIMAL(30,10) NOT NULL,"
                    + "total_received DECIMAL(30,10) NOT NULL, total_disbursed DECIMAL(30,10) NOT NULL,"
                    + "total_returns DECIMAL(30,10) NOT NULL, outstanding DECIMAL(30,10) NOT NULL,"
                    + "big_sales DECIMAL(30,10) NOT NULL, medium_sales DECIMAL(30,10) NOT NULL,"
                    + "retail_sales DECIMAL(30,10) NOT NULL, total_stock_loss DECIMAL(30,10) NOT NULL,"
                    + "monthly_1 DECIMAL(30,10) NOT NULL, monthly_2 DECIMAL(30,10) NOT NULL,"
                    + "monthly_3 DECIMAL(30,10) NOT NULL, monthly_4 DECIMAL(30,10) NOT NULL,"
                    + "monthly_5 DECIMAL(30,10) NOT NULL, monthly_6 DECIMAL(30,10) NOT NULL,"
                    + "monthly_7 DECIMAL(30,10) NOT NULL, monthly_8 DECIMAL(30,10) NOT NULL,"
                    + "monthly_9 DECIMAL(30,10) NOT NULL, monthly_10 DECIMAL(30,10) NOT NULL,"
                    + "monthly_11 DECIMAL(30,10) NOT NULL, monthly_12 DECIMAL(30,10) NOT NULL,"
                    + "PRIMARY KEY (id))");
        }
        dashboard.invalidateCache();
        assertMoney(assertMatchesRebuild(), "totalSales", "150");
    }

    @Test
    void cacheExpiresAfterThirtySecondsAndReturnedMapsAreIsolated() throws Exception {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                InvoiceStatus.CONFIRMED, "100", "0", "100", LocalDateTime.now());
        Map<String, Object> first = dashboard.getSummary();
        assertMoney(first, "totalSales", "100");
        // Mutating the returned map must not poison the cache.
        first.put("totalSales", new BigDecimal("99999"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> monthly = (List<Map<String, Object>>) first.get("monthlySales");
        try {
            monthly.get(0).put("value", new BigDecimal("88888"));
        } catch (UnsupportedOperationException immutable) {
            // Immutable monthly maps are even stronger isolation.
        }
        assertMoney(dashboard.getSummary(), "totalSales", "100");

        // Corrupt the stored row: within TTL the cache wins...
        jdbc.update("UPDATE dashboard_aggregate SET total_sales = 555 WHERE id = 1");
        assertMoney(dashboard.getSummary(), "totalSales", "100");
        // ...after expiry the stored row is re-read.
        expireCache();
        assertMoney(dashboard.getSummary(), "totalSales", "555");
        // A rebuild restores the true number.
        assertMoney(dashboard.rebuild(), "totalSales", "100");
    }

    private void expireCache() throws Exception {
        Field cacheField = DashboardSummaryService.class.getDeclaredField("cache");
        cacheField.setAccessible(true);
        Object cached = cacheField.get(dashboard);
        assertNotNull(cached);
        Class<?> recordClass = cached.getClass();
        var constructor = recordClass.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Field summaryField = recordClass.getDeclaredField("summary");
        Field generationField = recordClass.getDeclaredField("generation");
        summaryField.setAccessible(true);
        generationField.setAccessible(true);
        Object expired = constructor.newInstance(
                summaryField.get(cached), System.currentTimeMillis() - 1, generationField.get(cached));
        cacheField.set(dashboard, expired);
    }

    @Test
    void longRandomOperationSequenceNeverDrifts() {
        Random random = new Random(20261231L);
        List<Customer> customers = new ArrayList<>();
        List<Invoice> invoices = new ArrayList<>();
        List<Transaction> transactions = new ArrayList<>();
        List<StockReturnWaste> operations = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            customers.add(customer("C" + i, CustomerCategory.values()[i % 3]));
        }
        for (int step = 0; step < 300; step++) {
            int action = random.nextInt(10);
            try {
                switch (action) {
                    case 0, 1, 2 -> {
                        Customer c = random.nextBoolean() ? customers.get(random.nextInt(customers.size())) : null;
                        Invoice inv = invoice(c,
                                InvoiceType.values()[random.nextInt(3)],
                                random.nextBoolean() ? InvoiceDirection.SALE : InvoiceDirection.PURCHASE,
                                InvoiceStatus.values()[random.nextInt(3)],
                                String.valueOf(random.nextInt(2000) - 500),
                                String.valueOf(random.nextInt(100)),
                                String.valueOf(random.nextInt(2000) - 500),
                                LocalDateTime.now().minusDays(random.nextInt(800)));
                        invoices.add(inv);
                        if (random.nextBoolean()) {
                            item(inv, String.valueOf(random.nextInt(50)), random.nextBoolean());
                        }
                    }
                    case 3 -> {
                        if (!invoices.isEmpty()) {
                            Invoice inv = invoices.get(random.nextInt(invoices.size()));
                            inv.setTotal(BigDecimal.valueOf(random.nextInt(3000) - 1000));
                            inv.setStatus(InvoiceStatus.values()[random.nextInt(3)]);
                            inv.setType(InvoiceType.values()[random.nextInt(3)]);
                            invoiceRepository.saveAndFlush(inv);
                        }
                    }
                    case 4 -> transactions.add(transaction(
                            random.nextBoolean() ? customers.get(random.nextInt(customers.size())) : null,
                            !invoices.isEmpty() && random.nextBoolean()
                                    ? invoices.get(random.nextInt(invoices.size())) : null,
                            TransactionType.values()[random.nextInt(TransactionType.values().length)],
                            String.valueOf(random.nextInt(1000) - 200)));
                    case 5 -> {
                        if (!transactions.isEmpty()) {
                            Transaction t = transactions.remove(random.nextInt(transactions.size()));
                            transactionRepository.delete(t);
                        }
                    }
                    case 6 -> operations.add(operation(
                            random.nextBoolean() ? StockOperationType.RETURN : StockOperationType.WASTE,
                            random.nextBoolean() ? customers.get(random.nextInt(customers.size())) : null,
                            null, String.valueOf(random.nextInt(200)),
                            String.valueOf(random.nextInt(50)), "0.5"));
                    case 7 -> {
                        if (!operations.isEmpty()) {
                            StockReturnWaste op = operations.remove(random.nextInt(operations.size()));
                            returnWasteRepository.delete(op);
                        }
                    }
                    case 8 -> {
                        Customer c = customers.get(random.nextInt(customers.size()));
                        c.setCategory(CustomerCategory.values()[random.nextInt(3)]);
                        c.setVisible(random.nextBoolean());
                        customerRepository.saveAndFlush(c);
                    }
                    case 9 -> {
                        if (!invoices.isEmpty()) {
                            Invoice inv = invoices.remove(random.nextInt(invoices.size()));
                            invoiceItemRepository.deleteAll(invoiceItemRepository.findByInvoiceId(inv.getId()));
                            transactionRepository.deleteAll(transactionRepository.findByInvoiceId(inv.getId()));
                            transactions.removeIf(t -> t.getInvoice() != null
                                    && t.getInvoice().getId().equals(inv.getId()));
                            invoiceRepository.delete(inv);
                        }
                    }
                    default -> throw new IllegalStateException();
                }
            } catch (org.springframework.dao.DataIntegrityViolationException e) {
                // Foreign-key races in the random sequence are not dashboard
                // drift; the final comparison below is what matters.
            }
            if (step % 50 == 49) {
                assertMatchesRebuild();
            }
        }
        assertMatchesRebuild();
    }

    @Test
    void concurrentRebuildsWritersAndReadersConverge() throws Exception {
        Customer big = customer("Big", CustomerCategory.BIG_WHOLESALE);
        int writers = 6;
        int perWriter = 15;
        ExecutorService pool = Executors.newFixedThreadPool(writers + 4);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int w = 0; w < writers; w++) {
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < perWriter; i++) {
                        transaction(big, null, TransactionType.CUSTOMER_PAYMENT, "10");
                        if (i % 5 == 4) {
                            invoice(big, InvoiceType.BIG_WHOLESALE, InvoiceDirection.SALE,
                                    InvoiceStatus.CONFIRMED, "20", "0", "20", LocalDateTime.now());
                        }
                    }
                    return null;
                }));
            }
            for (int r = 0; r < 2; r++) {
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < 40; i++) {
                        dashboard.getSummary();
                    }
                    return null;
                }));
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < 10; i++) {
                        dashboard.rebuild();
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(90, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        awaitCleanAggregate();
        Map<String, Object> summary = assertMatchesRebuild();
        assertMoney(summary, "totalReceived", String.valueOf(writers * perWriter * 10));
        assertMoney(summary, "totalSales", String.valueOf(writers * 3 * 20));
        assertTrue(aggregateRepository.findById(1L).orElseThrow().getGeneration() > 0);
    }
}
