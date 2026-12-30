package com.baba.security;

import com.baba.Service.InvoiceService;
import com.baba.dto.InvoiceDTO;
import com.baba.dto.InvoiceItemDTO;
import com.baba.entity.*;
import com.baba.enums.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:invoice_item_warehouse_batch;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
class InvoiceItemWarehouseBatchTests {
    @Autowired EntityManager em;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired InvoiceService invoices;

    @Test
    void choosesLatestMovementByDirectionAndBatchesWarehouseLookup() {
        Warehouse first = warehouse("First");
        Warehouse second = warehouse("Second");
        Warehouse third = warehouse("Third");
        Product product = new Product(); product.setName("Batch movement product"); em.persist(product);
        Customer customer = new Customer(); customer.setName("Batch movement customer");
        customer.setCategory(CustomerCategory.BIG_WHOLESALE); em.persist(customer);
        Invoice sale = invoice("SALE-BATCH", InvoiceDirection.SALE, customer);
        Invoice purchase = invoice("PUR-BATCH", InvoiceDirection.PURCHASE, customer);
        sale.setCreatedAt(LocalDateTime.of(2026, 1, 1, 9, 0));
        purchase.setCreatedAt(sale.getCreatedAt().plusDays(1));
        InvoiceItem saleItem = item(sale, product);
        InvoiceItem secondSaleItem = item(sale, product);
        InvoiceItem noMovement = item(sale, product);
        InvoiceItem fourthSaleItem = item(sale, product);
        InvoiceItem purchaseItem = item(purchase, product);
        LocalDateTime older = LocalDateTime.of(2026, 1, 1, 10, 0);
        LocalDateTime latest = older.plusHours(1);
        movement(saleItem, first, MovementType.OUT, older);
        movement(saleItem, second, MovementType.OUT, latest);
        movement(saleItem, third, MovementType.OUT, latest);
        movement(saleItem, first, MovementType.IN, latest.plusHours(1));
        movement(secondSaleItem, second, MovementType.OUT, older);
        movement(fourthSaleItem, first, MovementType.OUT, older);
        movement(purchaseItem, first, MovementType.IN, older);
        movement(purchaseItem, second, MovementType.IN, latest);
        movement(purchaseItem, third, MovementType.OUT, latest.plusHours(1));
        em.flush(); em.clear();

        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        InvoiceDTO saleDto = invoices.getInvoice(sale.getId());
        assertTrue(statistics.getPrepareStatementCount() <= 4, "warehouse lookup must be batched");
        assertEquals(third.getId(), warehouse(saleDto, saleItem));
        assertEquals(second.getId(), warehouse(saleDto, secondSaleItem));
        assertNull(warehouse(saleDto, noMovement));
        assertEquals(first.getId(), warehouse(saleDto, fourthSaleItem));
        assertEquals(second.getId(), warehouse(invoices.getInvoice(purchase.getId()), purchaseItem));

        em.clear(); statistics.clear();
        var page = invoices.getInvoicePage("", null, null, null, false, false,
                null, null, null, 0, 20).content();
        assertTrue(statistics.getPrepareStatementCount() <= 6, "page must batch warehouse lookup");
        assertEquals(third.getId(), warehouse(find(page, sale.getId()), saleItem));
        assertEquals(second.getId(), warehouse(find(page, purchase.getId()), purchaseItem));
        assertEquals(java.util.List.of(purchase.getId(), sale.getId()),
                page.stream().map(InvoiceDTO::getId).toList());
        assertEquals(java.util.List.of(saleItem.getId(), secondSaleItem.getId(), noMovement.getId(), fourthSaleItem.getId()),
                find(page, sale.getId()).getItems().stream().map(InvoiceItemDTO::getId).toList());
        assertEquals(1, find(page, purchase.getId()).getItems().size());
        assertEquals(purchase.getId(), invoices.getInvoicePage("", null, null, null, false, false,
                null, null, null, 0, 1).content().get(0).getId());
        assertEquals(sale.getId(), invoices.getInvoicePage("", null, null, null, false, false,
                null, null, null, 1, 1).content().get(0).getId());
        em.clear(); statistics.clear();
        var all = invoices.getAllInvoices();
        assertTrue(statistics.getPrepareStatementCount() <= 5, "invoice list must batch warehouse lookup");
        assertEquals(third.getId(), warehouse(find(all, sale.getId()), saleItem));
        em.clear(); statistics.clear();
        var customerInvoices = invoices.getCustomerInvoices(customer.getId());
        assertTrue(statistics.getPrepareStatementCount() <= 5,
                "customer invoices must batch warehouse lookup: " + statistics.getPrepareStatementCount());
        assertEquals(third.getId(), warehouse(customerInvoices.get(0), saleItem));
    }

    private Warehouse warehouse(String name) {
        Warehouse value = new Warehouse(); value.setName(name); em.persist(value); return value;
    }

    private Invoice invoice(String number, InvoiceDirection direction, Customer customer) {
        Invoice value = new Invoice(); value.setInvoiceNumber(number); value.setDirection(direction);
        value.setCustomer(customer); value.setType(InvoiceType.BIG_WHOLESALE);
        value.setStatus(InvoiceStatus.CONFIRMED); em.persist(value); return value;
    }

    private InvoiceItem item(Invoice invoice, Product product) {
        InvoiceItem value = new InvoiceItem(); value.setInvoice(invoice); value.setProduct(product);
        value.setProductName(product.getName()); value.setQuantity(BigDecimal.valueOf(1));
        value.setUnitPrice(BigDecimal.ONE); value.setLineTotal(BigDecimal.ONE);
        em.persist(value); return value;
    }

    private void movement(InvoiceItem item, Warehouse warehouse, MovementType type, LocalDateTime at) {
        InventoryMovement value = new InventoryMovement(); value.setInvoiceItem(item);
        value.setProduct(item.getProduct()); value.setWarehouse(warehouse);
        value.setType(type); value.setQuantity(BigDecimal.valueOf(1)); value.setCreatedAt(at); em.persist(value);
    }

    private InvoiceDTO find(java.util.List<InvoiceDTO> invoices, Long id) {
        return invoices.stream().filter(invoice -> invoice.getId().equals(id)).findFirst().orElseThrow();
    }

    private Long warehouse(InvoiceDTO invoice, InvoiceItem item) {
        return invoice.getItems().stream().filter(row -> row.getId().equals(item.getId()))
                .findFirst().map(InvoiceItemDTO::getWarehouseId).orElse(null);
    }
}
