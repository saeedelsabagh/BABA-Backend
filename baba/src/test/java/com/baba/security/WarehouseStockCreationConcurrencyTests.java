package com.baba.security;

import com.baba.Service.InvoiceService;
import com.baba.Service.StockReturnWasteService;
import com.baba.Service.WarehouseStockService;
import com.baba.Service.WarehouseService;
import com.baba.dto.InvoiceDTO;
import com.baba.dto.InvoiceItemDTO;
import com.baba.dto.StockReturnWasteDTO;
import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.Customer;
import com.baba.entity.Product;
import com.baba.entity.ProductPrice;
import com.baba.entity.Warehouse;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceType;
import com.baba.enums.PriceCategory;
import com.baba.enums.StockOperationType;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.BusinessRuleException;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WarehouseStockCreationConcurrencyTests {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transaction;
    @Autowired WarehouseStockService stockService;
    @Autowired WarehouseService warehouseService;
    @Autowired WarehouseRepository warehouses;
    @Autowired WarehouseStockRepository stocks;
    @Autowired InvoiceService invoices;
    @Autowired StockReturnWasteService returns;

    @Test
    void deletionWaitsForStockCreationThenRejectsWarehouseWithStock() throws Exception {
        long[] ids = fixture(false);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var creator = pool.submit(() -> transaction.execute(ignored -> {
                warehouses.findByIdForUpdate(ids[0]).orElseThrow();
                locked.countDown();
                await(release);
                stockService.addProductToWarehouse(stock(ids[0], ids[1], 2));
                return null;
            }));
            assertTrue(locked.await(5, TimeUnit.SECONDS));
            var deletion = pool.submit(() -> warehouseService.delete(ids[0]));
            assertThrows(TimeoutException.class, () -> deletion.get(200, TimeUnit.MILLISECONDS));
            release.countDown();
            creator.get(5, TimeUnit.SECONDS);
            ExecutionException error = assertThrows(ExecutionException.class, () -> deletion.get(5, TimeUnit.SECONDS));
            assertInstanceOf(BusinessRuleException.class, error.getCause());
            assertEquals("Warehouse cannot be deleted while it has stock records or inventory history",
                    error.getCause().getMessage());
            assertTrue(warehouses.existsById(ids[0]));
            assertEquals(0,BigDecimal.valueOf(2).compareTo( stocks.findByWarehouseIdAndProductId(ids[0], ids[1]).orElseThrow().getQuantity()));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void duplicateWarehouseProductCreationWaitsThenRechecks() throws Exception {
        long[] ids = fixture(false);
        CountDownLatch created = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> transaction.execute(ignored -> {
                stockService.addProductToWarehouse(stock(ids[0], ids[1], 2));
                created.countDown();
                await(release);
                return null;
            }));
            if (!created.await(5, TimeUnit.SECONDS)) first.get(1, TimeUnit.SECONDS);
            assertEquals(0, created.getCount());
            var second = pool.submit(() -> {
                secondStarted.countDown();
                stockService.addProductToWarehouse(stock(ids[0], ids[1], 3));
            });
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            ExecutionException error = assertThrows(ExecutionException.class, () -> second.get(5, TimeUnit.SECONDS));
            assertInstanceOf(DuplicateResourceException.class, error.getCause());
            assertEquals(1, stocks.findByWarehouseId(ids[0]).size());
            assertEquals(0,BigDecimal.valueOf(2).compareTo( stocks.findByWarehouseIdAndProductId(ids[0], ids[1]).orElseThrow().getQuantity()));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentPurchasesCreateOneStockRowAndAddBothQuantities() throws Exception {
        long[] ids = fixture(true);
        CountDownLatch created = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> transaction.execute(ignored -> {
                invoices.create(purchase(ids, 2));
                created.countDown();
                await(release);
                return null;
            }));
            if (!created.await(5, TimeUnit.SECONDS)) first.get(1, TimeUnit.SECONDS);
            assertEquals(0, created.getCount());
            var second = pool.submit(() -> {
                secondStarted.countDown();
                invoices.create(purchase(ids, 3));
            });
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertEquals(1, stocks.findByWarehouseId(ids[0]).size());
            assertEquals(0,BigDecimal.valueOf(5).compareTo( stocks.findByWarehouseIdAndProductId(ids[0], ids[1]).orElseThrow().getQuantity()));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentReturnsCreateOneStockRowAndAddBothQuantities() throws Exception {
        long[] ids = fixture(false);
        CountDownLatch created = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> transaction.execute(ignored -> {
                returns.create(returnRequest(ids, 2));
                created.countDown();
                await(release);
                return null;
            }));
            if (!created.await(5, TimeUnit.SECONDS)) first.get(1, TimeUnit.SECONDS);
            assertEquals(0, created.getCount());
            var second = pool.submit(() -> {
                secondStarted.countDown();
                returns.create(returnRequest(ids, 3));
            });
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertEquals(1, stocks.findByWarehouseId(ids[0]).size());
            assertEquals(0,BigDecimal.valueOf(5).compareTo( stocks.findByWarehouseIdAndProductId(ids[0], ids[1]).orElseThrow().getQuantity()));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private long[] fixture(boolean withCustomer) {
        return transaction.execute(ignored -> {
            Warehouse warehouse = new Warehouse();
            warehouse.setName("Concurrent stock warehouse " + System.nanoTime());
            em.persist(warehouse);
            Product product = new Product();
            product.setName("Concurrent stock product " + System.nanoTime());
            product.setPurchasePrice(BigDecimal.TEN);
            em.persist(product);
            ProductPrice price = new ProductPrice();
            price.setProduct(product);
            price.setCategory(PriceCategory.SMALL_WHOLESALE);
            price.setPrice(new BigDecimal("20"));
            em.persist(price);
            Customer customer = null;
            if (withCustomer) {
                customer = new Customer();
                customer.setName("Concurrent stock supplier " + System.nanoTime());
                customer.setCategory(CustomerCategory.SMALL_WHOLESALE);
                em.persist(customer);
            }
            em.flush();
            return new long[]{warehouse.getId(), product.getId(), customer == null ? 0 : customer.getId()};
        });
    }

    private WarehouseStockDTO stock(long warehouseId, long productId, int quantity) {
        WarehouseStockDTO request = new WarehouseStockDTO();
        request.setWarehouseId(warehouseId);
        request.setProductId(productId);
        request.setQuantity(BigDecimal.valueOf(quantity));
        return request;
    }

    private InvoiceDTO purchase(long[] ids, int quantity) {
        InvoiceItemDTO item = new InvoiceItemDTO();
        item.setWarehouseId(ids[0]);
        item.setProductId(ids[1]);
        item.setQuantity(BigDecimal.valueOf(quantity));
        InvoiceDTO request = new InvoiceDTO();
        request.setInvoiceNumber("PUR-CONCURRENT-" + System.nanoTime());
        request.setCustomerId(ids[2]);
        request.setDirection(InvoiceDirection.PURCHASE);
        request.setType(InvoiceType.SMALL_WHOLESALE);
        request.setItems(List.of(item));
        return request;
    }

    private StockReturnWasteDTO returnRequest(long[] ids, int quantity) {
        StockReturnWasteDTO request = new StockReturnWasteDTO();
        request.setType(StockOperationType.RETURN);
        request.setWarehouseId(ids[0]);
        request.setProductId(ids[1]);
        request.setQuantity(BigDecimal.valueOf(quantity));
        request.setOperationDate(LocalDate.now());
        return request;
    }

    private void await(CountDownLatch latch) {
        try { if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("first transaction did not resume"); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new RuntimeException(error); }
    }
}
