package com.baba.security;

import com.baba.Service.StockReturnWasteService;
import com.baba.dto.ReturnableInvoiceItemDTO;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:returnable_invoice_items_batch;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
class ReturnableInvoiceItemsBatchTests {
    @Autowired EntityManager em;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired StockReturnWasteService service;

    @Test
    void filtersInDatabaseAndFetchesItemsAndLatestOutWarehousesInBatches() {
        LocalDate day = LocalDate.of(2026, 2, 1);
        Warehouse first = warehouse("Returnable first");
        Warehouse second = warehouse("Returnable second");
        Product product = new Product(); product.setName("Returnable batch product"); em.persist(product);
        Customer customer = new Customer(); customer.setName("Returnable batch customer");
        customer.setCategory(CustomerCategory.BIG_WHOLESALE); em.persist(customer);

        Invoice small = invoice("RETURNABLE-SMALL", InvoiceType.SMALL_WHOLESALE,
                InvoiceDirection.SALE, InvoiceStatus.CONFIRMED, customer, day.atTime(10, 0));
        InvoiceItem available = item(small, product, 5, 2);
        InvoiceItem exhausted = item(small, product, 3, 3);
        InvoiceItem noMovement = item(small, product, 1, 0);
        LocalDateTime at = day.atTime(11, 0);
        movement(available, first, MovementType.OUT, at);
        movement(available, second, MovementType.OUT, at);
        movement(available, first, MovementType.IN, at.plusHours(1));
        movement(exhausted, first, MovementType.OUT, at);

        Invoice big = invoice("RETURNABLE-BIG", InvoiceType.BIG_WHOLESALE,
                InvoiceDirection.SALE, InvoiceStatus.CONFIRMED, customer, day.atTime(9, 0));
        InvoiceItem bigItem = item(big, product, 2, 0);
        invoice("RETURNABLE-DRAFT", InvoiceType.SMALL_WHOLESALE,
                InvoiceDirection.SALE, InvoiceStatus.DRAFT, customer, day.atTime(8, 0));
        Invoice purchase = invoice("PUR-RETURNABLE", InvoiceType.SMALL_WHOLESALE,
                InvoiceDirection.PURCHASE, InvoiceStatus.CONFIRMED, customer, day.atTime(7, 0));
        item(purchase, product, 2, 0);
        Invoice otherDay = invoice("RETURNABLE-OTHER-DAY", InvoiceType.SMALL_WHOLESALE,
                InvoiceDirection.SALE, InvoiceStatus.CONFIRMED, customer, day.minusDays(1).atTime(10, 0));
        item(otherDay, product, 2, 0);
        em.flush(); em.clear();

        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        List<ReturnableInvoiceItemDTO> defaults = service.getReturnableInvoiceItems(day, null, null);
        assertTrue(statistics.getPrepareStatementCount() <= 3,
                "invoice, items and warehouse lookup must be batched: " + statistics.getPrepareStatementCount());
        assertEquals(List.of(available.getId(), exhausted.getId(), noMovement.getId()),
                defaults.stream().map(ReturnableInvoiceItemDTO::getInvoiceItemId).toList());
        assertEquals(0,BigDecimal.valueOf(3).compareTo( defaults.get(0).getAvailableQuantity()));
        assertEquals(second.getId(), defaults.get(0).getWarehouseId());
        assertNull(defaults.get(2).getWarehouseId());

        em.clear(); statistics.clear();
        List<ReturnableInvoiceItemDTO> customerRows = service.getReturnableInvoiceItems(day, customer.getId(), null);
        assertTrue(statistics.getPrepareStatementCount() <= 4);
        assertEquals(List.of(available.getId(), exhausted.getId(), noMovement.getId(), bigItem.getId()),
                customerRows.stream().map(ReturnableInvoiceItemDTO::getInvoiceItemId).toList());
        assertEquals(List.of(bigItem.getId()), service.getReturnableInvoiceItems(day,
                customer.getId(), InvoiceType.BIG_WHOLESALE).stream()
                .map(ReturnableInvoiceItemDTO::getInvoiceItemId).toList());
        assertEquals(List.of(bigItem.getId()), service.getReturnableInvoiceItems(day,
                null, InvoiceType.BIG_WHOLESALE).stream()
                .map(ReturnableInvoiceItemDTO::getInvoiceItemId).toList());
    }

    private Warehouse warehouse(String name) {
        Warehouse value = new Warehouse(); value.setName(name); em.persist(value); return value;
    }

    private Invoice invoice(String number, InvoiceType type, InvoiceDirection direction,
                            InvoiceStatus status, Customer customer, LocalDateTime at) {
        Invoice value = new Invoice(); value.setInvoiceNumber(number); value.setType(type);
        value.setDirection(direction); value.setStatus(status); value.setCustomer(customer);
        value.setCreatedAt(at); em.persist(value); return value;
    }

    private InvoiceItem item(Invoice invoice, Product product, int quantity, int returned) {
        InvoiceItem value = new InvoiceItem(); value.setInvoice(invoice); value.setProduct(product);
        value.setProductName(product.getName()); value.setQuantity(BigDecimal.valueOf(quantity));
        value.setReturnedQuantity(BigDecimal.valueOf(returned)); value.setUnitPrice(BigDecimal.ONE);
        value.setLineTotal(BigDecimal.valueOf(quantity)); em.persist(value); return value;
    }

    private void movement(InvoiceItem item, Warehouse warehouse, MovementType type, LocalDateTime at) {
        InventoryMovement value = new InventoryMovement(); value.setInvoiceItem(item);
        value.setProduct(item.getProduct()); value.setWarehouse(warehouse);
        value.setType(type); value.setQuantity(BigDecimal.valueOf(1)); value.setCreatedAt(at); em.persist(value);
    }
}
