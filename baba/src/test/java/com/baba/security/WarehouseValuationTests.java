package com.baba.security;

import com.baba.Service.WarehouseStockService;
import com.baba.controller.WarehouseStockController;
import com.baba.entity.*;
import com.baba.enums.*;
import com.baba.dto.WarehouseStockDTO;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties="spring.datasource.url=jdbc:h2:mem:warehouse_valuation_tests;MODE=MySQL;DB_CLOSE_DELAY=-1")
class WarehouseValuationTests {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired WarehouseStockService stockService;
    @Autowired WarehouseStockController stockController;

    @AfterEach void clearRole() { SecurityContextHolder.clearContext(); }

    @Test void lowStockAlertsRespectThresholdAndUpdate() {
        long before = stockService.countLowStockItems();
        Long[] ids = tx.execute(status -> {
            Warehouse warehouse = new Warehouse(); warehouse.setName("Low stock test " + System.nanoTime()); em.persist(warehouse);
            Product low = product("Low stock item " + System.nanoTime());
            Product enough = product("Enough stock item " + System.nanoTime());
            WarehouseStock first = new WarehouseStock(); first.setWarehouse(warehouse); first.setProduct(low);
            first.setQuantity(BigDecimal.valueOf(2)); first.setLowStockThreshold(BigDecimal.valueOf(3)); em.persist(first);
            WarehouseStock second = new WarehouseStock(); second.setWarehouse(warehouse); second.setProduct(enough);
            second.setQuantity(BigDecimal.valueOf(4)); second.setLowStockThreshold(BigDecimal.valueOf(3)); em.persist(second);
            em.flush();
            return new Long[]{first.getId(), second.getId()};
        });
        var alerts = stockService.getLowStockItems();
        assertEquals(before + 1, stockService.countLowStockItems());
        assertTrue(alerts.stream().anyMatch(item -> item.getId().equals(ids[0])));
        assertFalse(alerts.stream().anyMatch(item -> item.getId().equals(ids[1])));
        var first = alerts.stream().filter(item -> item.getId().equals(ids[0])).findFirst().orElseThrow();
        stockService.updateLowStockThreshold(ids[0], BigDecimal.ONE, first.getVersion());
        assertEquals(before, stockService.countLowStockItems());
    }

    private void role(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "valuation-test", "", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @Test void supplierPriceValuesStockAndEmployeeCannotReadValuation() {
        Long[] ids = tx.execute(status -> {
            Warehouse warehouse = new Warehouse(); warehouse.setName("Valuation warehouse"); em.persist(warehouse);
            Customer supplier = new Customer(); supplier.setName("Valuation trader");
            supplier.setCategory(CustomerCategory.BIG_WHOLESALE); em.persist(supplier);
            Product explicit = product("A assigned product");
            explicit.setPurchasePrice(new BigDecimal("99.00"));
            Product legacy = product("B old purchase product");
            Product unknown = product("C unknown product");
            price(supplier, explicit, "12.50");
            price(supplier, legacy, "7.25");
            stock(warehouse, explicit, 4, supplier.getId());
            stock(warehouse, legacy, 3, null);
            stock(warehouse, unknown, 2, null);

            Invoice invoice = new Invoice(); invoice.setInvoiceNumber("PUR-VALUATION-TEST");
            invoice.setCustomer(supplier); invoice.setDirection(InvoiceDirection.PURCHASE);
            invoice.setType(InvoiceType.BIG_WHOLESALE); invoice.setStatus(InvoiceStatus.CONFIRMED);
            em.persist(invoice);
            InvoiceItem item = new InvoiceItem(); item.setInvoice(invoice); item.setProduct(legacy);
            item.setProductName(legacy.getName()); item.setQuantity(BigDecimal.valueOf(3));
            item.setUnitPrice(new BigDecimal("7.25")); item.setLineTotal(new BigDecimal("21.75"));
            em.persist(item);
            InventoryMovement movement = new InventoryMovement(); movement.setWarehouse(warehouse);
            movement.setProduct(legacy); movement.setInvoiceItem(item); movement.setType(MovementType.IN);
            movement.setQuantity(BigDecimal.valueOf(3)); em.persist(movement);
            em.flush();
            return new Long[]{warehouse.getId(), supplier.getId(), explicit.getId()};
        });

        role("ADMIN");
        List<WarehouseStockDTO> rows = stockService.getWarehouseItems(ids[0]);
        assertEquals(3, rows.size());
        assertEquals(0, rows.get(0).getStockValue().compareTo(new BigDecimal("50.00")));
        assertEquals("Valuation trader", rows.get(0).getValuationSupplierName());
        assertEquals(0, rows.get(1).getStockValue().compareTo(new BigDecimal("21.75")));
        assertNull(rows.get(2).getStockValue());
        assertEquals("SUPPLIER_REQUIRED", rows.get(2).getValuationStatus());

        tx.executeWithoutResult(status -> em.createQuery("update Product p set p.purchasePrice = :price where p.name = :name")
                .setParameter("price", new BigDecimal("8.50"))
                .setParameter("name", "C unknown product").executeUpdate());
        WarehouseStockDTO manuallyPriced = stockService.getWarehouseItems(ids[0]).get(2);
        assertEquals("MANUAL_PRICE", manuallyPriced.getValuationStatus());
        assertEquals(0, manuallyPriced.getStockValue().compareTo(new BigDecimal("17.00")));

        tx.executeWithoutResult(status -> em.createQuery("update CustomerPrice p set p.price = :price where p.product.id = :id")
                .setParameter("price", new BigDecimal("15.00")).setParameter("id", ids[2]).executeUpdate());
        assertEquals(0, stockService.getWarehouseItems(ids[0]).get(0).getStockValue()
                .compareTo(new BigDecimal("60.00")));

        tx.executeWithoutResult(status -> {
            Customer supplier = new Customer(); supplier.setName("Latest trader");
            supplier.setCategory(CustomerCategory.SMALL_WHOLESALE); em.persist(supplier);
            Product product = em.find(Product.class, ids[2]);
            Invoice invoice = new Invoice(); invoice.setInvoiceNumber("PUR-LATEST-VALUATION");
            invoice.setCustomer(supplier); invoice.setDirection(InvoiceDirection.PURCHASE);
            invoice.setType(InvoiceType.SMALL_WHOLESALE); invoice.setStatus(InvoiceStatus.CONFIRMED); em.persist(invoice);
            InvoiceItem item = new InvoiceItem(); item.setInvoice(invoice); item.setProduct(product);
            item.setProductName(product.getName()); item.setQuantity(BigDecimal.valueOf(1));
            item.setUnitPrice(new BigDecimal("8.25")); item.setLineTotal(new BigDecimal("8.25")); em.persist(item);
            InventoryMovement movement = new InventoryMovement(); movement.setWarehouse(em.find(Warehouse.class, ids[0]));
            movement.setProduct(product); movement.setInvoiceItem(item); movement.setType(MovementType.IN);
            movement.setQuantity(BigDecimal.valueOf(1)); em.persist(movement);
        });
        WarehouseStockDTO selected = stockService.getWarehouseItems(ids[0]).get(0);
        assertEquals("Valuation trader", selected.getValuationSupplierName());
        assertEquals(0, selected.getPurchaseUnitCost().compareTo(new BigDecimal("15.00")));
        assertEquals(0, selected.getStockValue().compareTo(new BigDecimal("60.00")));

        Long unpricedSupplierId = tx.execute(status -> {
            Customer supplier = new Customer(); supplier.setName("Unpriced trader");
            supplier.setCategory(CustomerCategory.BIG_WHOLESALE); em.persist(supplier); em.flush();
            return supplier.getId();
        });
        assertTrue(stockService.getValuationSuppliers(selected.getId()).stream()
                .anyMatch(option -> option.supplierId().equals(unpricedSupplierId) && option.price() == null));
        WarehouseStockDTO manual = stockService.setValuationSupplier(selected.getId(), unpricedSupplierId, selected.getVersion());
        assertEquals("Unpriced trader", manual.getValuationSupplierName());
        assertEquals("MANUAL_PRICE", manual.getValuationStatus());
        assertEquals(0, manual.getPurchaseUnitCost().compareTo(new BigDecimal("99.00")));
        assertEquals(0, manual.getStockValue().compareTo(new BigDecimal("396.00")));
        assertEquals(0, stockService.getWarehouseItems(ids[0]).get(0).getStockValue()
                .compareTo(new BigDecimal("396.00")));

        WarehouseStockDTO automatic = stockService.setValuationSupplier(selected.getId(), null, manual.getVersion());
        assertEquals("Latest trader", automatic.getValuationSupplierName());
        assertEquals(0, automatic.getPurchaseUnitCost().compareTo(new BigDecimal("8.25")));
        assertEquals(0, automatic.getStockValue().compareTo(new BigDecimal("33.00")));

        role("EMPLOYEE");
        rows = stockService.getWarehouseItems(ids[0]);
        assertEquals(3, rows.size());
        assertNull(rows.get(0).getPurchaseUnitCost());
        assertNull(rows.get(0).getStockValue());
        assertNull(rows.get(0).getValuationSupplierName());
        assertNull(rows.get(0).getValuationSupplierId());
        long stockId = rows.get(0).getId();
        assertThrows(AccessDeniedException.class, () -> stockController.getValuationSuppliers(stockId));
    }

    @Test void adminCanListWarehouseWithoutSupplier() {
        Long warehouseId = tx.execute(status -> {
            Warehouse warehouse = new Warehouse();
            warehouse.setName("No supplier " + System.nanoTime());
            em.persist(warehouse);
            stock(warehouse, product("No supplier item " + System.nanoTime()), 2, null);
            em.flush();
            return warehouse.getId();
        });
        role("ADMIN");
        List<WarehouseStockDTO> rows = stockService.getWarehouseItems(warehouseId);
        assertEquals(1, rows.size());
        assertNull(rows.get(0).getValuationSupplierId());
        assertEquals("SUPPLIER_REQUIRED", rows.get(0).getValuationStatus());
    }

    private Product product(String name) {
        Product product = new Product(); product.setName(name); em.persist(product); return product;
    }
    private void price(Customer supplier, Product product, String amount) {
        CustomerPrice price = new CustomerPrice(); price.setCustomer(supplier); price.setProduct(product);
        price.setPrice(new BigDecimal(amount)); em.persist(price);
    }
    private void stock(Warehouse warehouse, Product product, int quantity, Long supplierId) {
        WarehouseStock stock = new WarehouseStock(); stock.setWarehouse(warehouse); stock.setProduct(product);
        stock.setQuantity(BigDecimal.valueOf(quantity)); stock.setValuationSupplierId(supplierId); em.persist(stock);
    }
}
