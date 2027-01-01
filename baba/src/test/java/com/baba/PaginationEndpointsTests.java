package com.baba;

import com.baba.Service.CustomerLedgerService;
import com.baba.Service.CustomerPriceService;
import com.baba.Service.ExternalManufacturingService;
import com.baba.Service.InventoryMovementService;
import com.baba.Service.InvoiceService;
import com.baba.Service.ProductService;
import com.baba.Service.RegistrationCodeService;
import com.baba.Service.StockReturnWasteService;
import com.baba.Service.TransactionService;
import com.baba.Service.UserManagementService;
import com.baba.Service.WarehouseStockService;
import com.baba.entity.Customer;
import com.baba.entity.CustomerPrice;
import com.baba.entity.ExternalManufacturingMaterial;
import com.baba.entity.ExternalManufacturingOrder;
import com.baba.entity.InventoryMovement;
import com.baba.entity.Invoice;
import com.baba.entity.Product;
import com.baba.entity.ProductPrice;
import com.baba.entity.RegistrationCode;
import com.baba.entity.StockReturnWaste;
import com.baba.entity.Transaction;
import com.baba.entity.User;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.CustomerCategory;
import com.baba.enums.ExternalManufacturingStatus;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.MovementType;
import com.baba.enums.PaymentMethod;
import com.baba.enums.PriceCategory;
import com.baba.enums.Role;
import com.baba.enums.StockOperationType;
import com.baba.enums.TransactionType;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Service-level tests for the paginated endpoints added for the list
 * screens (second page, keyword search and the summary totals). HTTP
 * tests are avoided on purpose: they cannot run in this environment.
 */
@SpringBootTest
@Transactional
class PaginationEndpointsTests {
    private static final String MARKER = "Pgtest" + Long.toHexString(System.nanoTime());

    @Autowired EntityManager em;
    @Autowired InventoryMovementService movements;
    @Autowired StockReturnWasteService returnsWaste;
    @Autowired ExternalManufacturingService manufacturing;
    @Autowired WarehouseStockService stocks;
    @Autowired ProductService products;
    @Autowired CustomerPriceService customerPrices;
    @Autowired UserManagementService users;
    @Autowired RegistrationCodeService codes;
    @Autowired TransactionService transactions;
    @Autowired InvoiceService invoices;
    @Autowired CustomerLedgerService ledger;

    @AfterEach
    void clearRole() {
        SecurityContextHolder.clearContext();
    }

    private void admin() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "pagination-test", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    private Warehouse warehouse(String name) {
        Warehouse warehouse = new Warehouse();
        warehouse.setName(name);
        em.persist(warehouse);
        return warehouse;
    }

    private Product product(String name) {
        Product product = new Product();
        product.setName(name);
        product.setCode(MARKER + "-code");
        product.setUnit("kg");
        em.persist(product);
        return product;
    }

    private Customer customer(String name) {
        Customer customer = new Customer();
        customer.setName(name);
        customer.setCategory(CustomerCategory.BIG_WHOLESALE);
        em.persist(customer);
        return customer;
    }

    private static void amount(BigDecimal actual, String expected) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "expected " + expected + " but was " + actual);
    }

    @Test
    void movementPageSearchesAndSummaryCoversAllMatches() {
        Warehouse warehouse = warehouse(MARKER + " warehouse");
        Product product = product(MARKER + " product");
        movement(warehouse, product, MovementType.IN, "2026-01-01T10:00");
        movement(warehouse, product, MovementType.OUT, "2026-01-02T10:00");
        movement(warehouse, product, MovementType.ADJUSTMENT, "2026-01-03T10:00");
        em.flush();

        var first = movements.getMovementPage(MARKER, null, null, null, null, null, 0, 2);
        assertEquals(3, first.totalElements());
        assertEquals(2, first.content().size());
        assertTrue(first.hasNext());
        assertEquals(MovementType.ADJUSTMENT, first.content().get(0).getType());
        var second = movements.getMovementPage(MARKER, null, null, null, null, null, 1, 2);
        assertEquals(1, second.content().size());
        assertEquals(MovementType.IN, second.content().get(0).getType());
        assertFalse(second.hasNext());

        var summary = movements.getMovementSummary(MARKER, null, null, null, null, null);
        assertEquals(3, summary.total());
        assertEquals(1, summary.inCount());
        assertEquals(1, summary.outCount());

        var outOnly = movements.getMovementPage(null, warehouse.getId(), product.getId(),
                MovementType.OUT, LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 2), 0, 20);
        assertEquals(1, outOnly.totalElements());
        assertEquals(MovementType.OUT, outOnly.content().get(0).getType());
    }

    private void movement(Warehouse warehouse, Product product, MovementType type, String createdAt) {
        InventoryMovement movement = new InventoryMovement();
        movement.setWarehouse(warehouse);
        movement.setProduct(product);
        movement.setType(type);
        movement.setQuantity(BigDecimal.ONE);
        movement.setCreatedAt(LocalDateTime.parse(createdAt));
        movement.setNotes(MARKER + " note");
        em.persist(movement);
    }

    @Test
    void returnsWastePageSearchesAndSummaryIsUnfiltered() {
        var before = returnsWaste.getSummary();
        Warehouse warehouse = warehouse(MARKER + " returns warehouse");
        Product product = product(MARKER + " returns product");
        Customer customer = customer(MARKER + " returns customer");
        operation(warehouse, product, customer, StockOperationType.RETURN, "30");
        operation(warehouse, product, null, StockOperationType.WASTE, "12.50");
        em.flush();

        var page = returnsWaste.getPage(MARKER, null, warehouse.getId(), null, null, 0, 1);
        assertEquals(2, page.totalElements());
        assertEquals(1, page.content().size());
        assertTrue(page.hasNext());
        var second = returnsWaste.getPage(MARKER, null, warehouse.getId(), null, null, 1, 1);
        assertEquals(1, second.content().size());
        assertFalse(second.hasNext());

        var wasteOnly = returnsWaste.getPage(null, StockOperationType.WASTE,
                warehouse.getId(), null, null, 0, 20);
        assertEquals(1, wasteOnly.totalElements());

        var after = returnsWaste.getSummary();
        assertEquals(before.returnsCount() + 1, after.returnsCount());
        assertEquals(before.wasteCount() + 1, after.wasteCount());
        amount(after.wasteTotalValue().subtract(before.wasteTotalValue()), "12.50");
        amount(after.returnsTotalValue().subtract(before.returnsTotalValue()), "30");
        amount(after.operationsTotalValue().subtract(before.operationsTotalValue()), "42.50");

        // Keyword summary covers exactly the rows the keyword page shows.
        var filtered = returnsWaste.getSummary(MARKER);
        assertEquals(1, filtered.returnsCount());
        assertEquals(1, filtered.wasteCount());
        amount(filtered.wasteTotalValue(), "12.50");
        amount(filtered.returnsTotalValue(), "30");
        amount(filtered.operationsTotalValue(), "42.50");

        var none = returnsWaste.getSummary(MARKER + "-absent");
        assertEquals(0, none.returnsCount());
        assertEquals(0, none.wasteCount());
        amount(none.returnsTotalValue(), "0");
        amount(none.operationsTotalValue(), "0");
    }

    private void operation(Warehouse warehouse, Product product, Customer customer,
                           StockOperationType type, String totalValue) {
        StockReturnWaste operation = new StockReturnWaste();
        operation.setOperationNumber(MARKER + "-" + type);
        operation.setType(type);
        operation.setWarehouse(warehouse);
        operation.setProduct(product);
        operation.setCustomer(customer);
        operation.setQuantity(BigDecimal.ONE);
        operation.setOperationDate(LocalDate.of(2026, 1, 5));
        operation.setTotalValue(new BigDecimal(totalValue));
        operation.setReferenceNumber(MARKER + " ref");
        em.persist(operation);
    }

    @Test
    void externalManufacturingPageKeepsEmbeddedLinesAndFactoriesAreDistinct() {
        Warehouse warehouse = warehouse(MARKER + " factory warehouse");
        Product product = product(MARKER + " factory product");
        ExternalManufacturingOrder first = order(warehouse, MARKER + " factory",
                ExternalManufacturingStatus.IN_PROGRESS, LocalDate.of(2026, 1, 1));
        ExternalManufacturingMaterial material = new ExternalManufacturingMaterial();
        material.setOrder(first);
        material.setProduct(product);
        material.setWarehouse(warehouse);
        material.setQuantitySent(BigDecimal.valueOf(3));
        em.persist(material);
        order(warehouse, MARKER + " factory", ExternalManufacturingStatus.COMPLETED,
                LocalDate.of(2026, 1, 2));
        order(warehouse, MARKER + " other factory", ExternalManufacturingStatus.IN_PROGRESS,
                LocalDate.of(2026, 1, 3));
        em.flush();
        em.clear(); // load the embedded lines from the database, like a fresh request

        var page = manufacturing.getPage(MARKER, null, null, null, null, 0, 1);
        assertEquals(3, page.totalElements());
        assertEquals(1, page.content().size());
        var second = manufacturing.getPage(MARKER + " factory", MARKER + " factory",
                null, null, null, 1, 1);
        assertEquals(2, second.totalElements());
        assertEquals(1, second.content().size());
        assertEquals(first.getId(), second.content().get(0).getId());
        assertEquals(1, second.content().get(0).getMaterials().size());
        assertEquals(product.getId(), second.content().get(0).getMaterials().get(0).getProductId());

        var completed = manufacturing.getPage(null, MARKER + " factory",
                ExternalManufacturingStatus.COMPLETED, null, null, 0, 20);
        assertEquals(1, completed.totalElements());

        List<String> factories = manufacturing.getFactories();
        assertEquals(1, factories.stream().filter(f -> f.equals(MARKER + " factory")).count());
        assertTrue(factories.contains(MARKER + " other factory"));
    }

    private ExternalManufacturingOrder order(Warehouse warehouse, String factory,
                                             ExternalManufacturingStatus status, LocalDate date) {
        ExternalManufacturingOrder order = new ExternalManufacturingOrder();
        order.setOrderNumber("MO-" + MARKER + "-" + System.nanoTime());
        order.setManufacturer(factory);
        order.setSourceWarehouse(warehouse);
        order.setReceivingWarehouse(warehouse);
        order.setStatus(status);
        order.setOrderDate(date);
        em.persist(order);
        return order;
    }

    @Test
    void lowStockAndWarehouseItemsPagesAndSummary() {
        admin();
        Warehouse warehouse = warehouse(MARKER + " stock warehouse");
        Product valued = product(MARKER + " A valued");
        valued.setPurchasePrice(new BigDecimal("10"));
        Product empty = product(MARKER + " B empty");
        Product unvalued = product(MARKER + " C unvalued");
        stock(warehouse, valued, "5", "10");
        stock(warehouse, empty, "0", "0");
        stock(warehouse, unvalued, "2", "1");
        em.flush();

        var lowStock = stocks.getLowStockPage(MARKER, warehouse.getId(), 0, 1);
        assertEquals(2, lowStock.totalElements());
        assertEquals(empty.getId(), lowStock.content().get(0).getProductId());
        var lowStockSecond = stocks.getLowStockPage(MARKER, warehouse.getId(), 1, 1);
        assertEquals(valued.getId(), lowStockSecond.content().get(0).getProductId());

        var items = stocks.getWarehouseItemsPage(warehouse.getId(), MARKER, 0, 2);
        assertEquals(3, items.totalElements());
        assertEquals(valued.getId(), items.content().get(0).getProductId());
        amount(items.content().get(0).getStockValue(), "50");
        var itemsSecond = stocks.getWarehouseItemsPage(warehouse.getId(), MARKER, 1, 2);
        assertEquals(1, itemsSecond.content().size());
        assertEquals(unvalued.getId(), itemsSecond.content().get(0).getProductId());
        assertNull(itemsSecond.content().get(0).getStockValue());

        var summary = stocks.getWarehouseItemsSummary(warehouse.getId());
        assertEquals(3, summary.itemCount());
        assertEquals(2, summary.inStockCount());
        amount(summary.stockValue(), "50");
        assertEquals(1, summary.unvaluedCount());
    }

    private void stock(Warehouse warehouse, Product product, String quantity, String threshold) {
        WarehouseStock stock = new WarehouseStock();
        stock.setWarehouse(warehouse);
        stock.setProduct(product);
        stock.setQuantity(new BigDecimal(quantity));
        stock.setLowStockThreshold(new BigDecimal(threshold));
        em.persist(stock);
    }

    @Test
    void productCustomerPriceAndProductRowsPages() {
        Customer customer = customer(MARKER + " price customer");
        Product first = product(MARKER + " A priced");
        first.setWholesalePrice(new BigDecimal("100"));
        first.setPurchasePrice(new BigDecimal("40"));
        Product second = product(MARKER + " B priced");
        productPrice(first, PriceCategory.MEDIUM_WHOLESALE, "90");
        productPrice(first, PriceCategory.SMALL_WHOLESALE, "120");
        CustomerPrice customerPrice = new CustomerPrice();
        customerPrice.setCustomer(customer);
        customerPrice.setProduct(first);
        customerPrice.setPrice(new BigDecimal("77"));
        em.persist(customerPrice);
        em.flush();

        var productPage = products.getProductPage(MARKER, 1, 1);
        assertEquals(2, productPage.totalElements());
        assertEquals(second.getId(), productPage.content().get(0).getId());

        var pricePage = customerPrices.getCustomerPricePage(MARKER, customer.getId(), 0, 20);
        assertEquals(1, pricePage.totalElements());
        amount(pricePage.content().get(0).getPrice(), "77");

        var rows = customerPrices.getProductRowsPage(customer.getId(), MARKER, 0, 1);
        assertEquals(2, rows.totalElements());
        var row = rows.content().get(0);
        assertEquals(first.getId(), row.id());
        amount(row.retailPrice(), "120");
        amount(row.wholesalePrice(), "90");
        amount(row.purchasePrice(), "40");
        amount(row.customerPrice(), "77");
        assertEquals(customerPrice.getId(), row.customerPriceId());
        var rowsSecond = customerPrices.getProductRowsPage(customer.getId(), MARKER, 1, 1);
        assertEquals(second.getId(), rowsSecond.content().get(0).id());
        assertNull(rowsSecond.content().get(0).customerPrice());
        assertNull(rowsSecond.content().get(0).customerPriceId());
    }

    private void productPrice(Product product, PriceCategory category, String price) {
        ProductPrice productPrice = new ProductPrice();
        productPrice.setProduct(product);
        productPrice.setCategory(category);
        productPrice.setPrice(new BigDecimal(price));
        em.persist(productPrice);
    }

    @Test
    void adminUsersAndRegistrationCodesPages() {
        User first = new User(MARKER + " one", MARKER.toLowerCase() + "1@example.test",
                "hash", Role.EMPLOYEE);
        User second = new User(MARKER + " two", MARKER.toLowerCase() + "2@example.test",
                "hash", Role.ADMIN);
        em.persist(first);
        em.persist(second);
        em.persist(new RegistrationCode(MARKER + "hash1", MARKER + " code one", first));
        em.persist(new RegistrationCode(MARKER + "hash2", MARKER + " code two", first));
        em.flush();

        var userPage = users.page(MARKER, 0, 1);
        assertEquals(2, userPage.totalElements());
        assertEquals(first.getId(), userPage.content().get(0).id());
        var userSecond = users.page(MARKER, 1, 1);
        assertEquals(second.getId(), userSecond.content().get(0).id());

        var codePage = codes.page(MARKER, 0, 1);
        assertEquals(2, codePage.totalElements());
        assertEquals(1, codePage.content().size());
        assertTrue(codePage.hasNext());
        var codeSecond = codes.page(MARKER, 1, 1);
        assertEquals(1, codeSecond.content().size());
        assertFalse(codeSecond.content().get(0).id().equals(codePage.content().get(0).id()));
    }

    @Test
    void transactionAndInvoiceSummariesCoverAllMatches() {
        Customer customer = customer(MARKER + " summary customer");
        transaction(customer, TransactionType.INCOME, "100");
        transaction(customer, TransactionType.CUSTOMER_PAYMENT, "50");
        transaction(customer, TransactionType.EXPENSE, "30");
        transaction(customer, null, "5");
        em.flush();

        var summary = transactions.getElectronicTransactionSummary(
                MARKER, PaymentMethod.CASH, customer.getId(), null, null);
        assertEquals(4, summary.count());
        amount(summary.received(), "150");
        amount(summary.spent(), "35");
        amount(summary.net(), "115");

        invoice(customer, MARKER + "-1", InvoiceDirection.SALE, "100", "10", "90");
        invoice(customer, MARKER + "-2", InvoiceDirection.SALE, "50", "0", "50");
        em.flush();

        var total = invoices.getInvoiceSummaryTotal(MARKER, InvoiceStatus.CONFIRMED,
                null, null, false, false, customer.getId(), null, null);
        assertEquals(2, total.count());
        amount(total.total(), "140");
        var drafts = invoices.getInvoiceSummaryTotal(MARKER, InvoiceStatus.DRAFT,
                null, null, false, false, customer.getId(), null, null);
        assertEquals(0, drafts.count());
        amount(drafts.total(), "0");
    }

    private void transaction(Customer customer, TransactionType type, String amount) {
        Transaction transaction = new Transaction();
        transaction.setCustomer(customer);
        transaction.setType(type);
        transaction.setPaymentMethod(PaymentMethod.CASH);
        transaction.setAmount(new BigDecimal(amount));
        transaction.setNotes(MARKER + " transaction");
        em.persist(transaction);
    }

    private Invoice invoice(Customer customer, String number, InvoiceDirection direction,
                            String subtotal, String discount, String total) {
        Invoice invoice = new Invoice();
        invoice.setCustomer(customer);
        invoice.setInvoiceNumber(number);
        invoice.setDirection(direction);
        invoice.setType(InvoiceType.BIG_WHOLESALE);
        invoice.setStatus(InvoiceStatus.CONFIRMED);
        invoice.setSubtotal(new BigDecimal(subtotal));
        invoice.setDiscount(new BigDecimal(discount));
        invoice.setTotal(new BigDecimal(total));
        em.persist(invoice);
        return invoice;
    }

    @Test
    void ledgerPageReportsPurchasesTotal() {
        Customer customer = customer(MARKER + " ledger customer");
        invoice(customer, MARKER + "-sale", InvoiceDirection.SALE, "100", "0", "100");
        invoice(customer, "PUR-" + MARKER, InvoiceDirection.PURCHASE, "40", "0", "40");
        em.flush();

        var page = ledger.forCustomerPage(customer.getId(), 0, 1, null);
        assertEquals(2, page.totalElements());
        amount(page.purchasesTotal(), "40");
        amount(page.currentBalance(), "60");

        var searched = ledger.forCustomerPage(customer.getId(), 0, 20, MARKER + "-sale");
        assertEquals(1, searched.totalElements());
        amount(searched.purchasesTotal(), "40");
    }
}
