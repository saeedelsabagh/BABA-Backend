package com.baba.security;

import com.baba.Service.StockReturnWasteService;
import com.baba.Service.TransactionService;
import com.baba.dto.StockReturnWasteDTO;
import com.baba.dto.TransactionDTO;
import com.baba.entity.Customer;
import com.baba.entity.Product;
import com.baba.entity.ProductPrice;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.CustomerCategory;
import com.baba.enums.PriceCategory;
import com.baba.enums.StockOperationType;
import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerRepository;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.WarehouseStockRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StockReturnWasteConcurrencyTests {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transaction;
    @Autowired StockReturnWasteService service;
    @Autowired StockReturnWasteRepository operations;
    @Autowired WarehouseStockRepository stocks;
    @Autowired CustomerRepository customers;
    @Autowired TransactionService transactions;

    @Test
    void paymentAndReturnCreationUseTheLatestCustomerBalance() throws Exception {
        Fixture fixture = create(StockOperationType.RETURN);
        assertNull(race(() -> transactions.createCustomerTransaction(fixture.customerId(), payment(fixture, "5"), null),
                () -> service.create(request(fixture, 2))));
        assertBalance(fixture, "65");
        assertEquals(0, BigDecimal.valueOf(3).compareTo(quantity(fixture)));
    }

    @Test
    void paymentAndWasteCreationUseTheLatestCustomerBalance() throws Exception {
        Fixture fixture = create(StockOperationType.WASTE);
        assertNull(race(() -> transactions.createCustomerTransaction(fixture.customerId(), payment(fixture, "5"), null),
                () -> service.create(request(fixture, 2))));
        assertBalance(fixture, "65");
        assertEquals(0, BigDecimal.valueOf(7).compareTo(quantity(fixture)));
    }

    @Test
    void paymentAndWasteUpdatePreserveBothBalanceChanges() throws Exception {
        Fixture fixture = create(StockOperationType.WASTE);
        assertNull(race(() -> service.update(fixture.operationId(), request(fixture, 3)),
                () -> transactions.createCustomerTransaction(fixture.customerId(), payment(fixture, "5"), null)));
        assertBalance(fixture, "65");
        assertEquals(0, BigDecimal.valueOf(7).compareTo(quantity(fixture)));
    }

    @Test
    void paymentAndReturnDeletionPreserveBothBalanceChanges() throws Exception {
        Fixture fixture = create(StockOperationType.RETURN);
        assertNull(race(() -> transactions.createCustomerTransaction(fixture.customerId(), payment(fixture, "5"), null),
                () -> service.delete(fixture.operationId())));
        assertBalance(fixture, "95");
        assertEquals(0, BigDecimal.valueOf(0).compareTo(quantity(fixture)));
    }

    @Test
    void changingReturnCustomerLocksBothBalances() throws Exception {
        Fixture fixture = create(StockOperationType.RETURN);
        Long secondId = transaction.execute(ignored -> {
            Customer second = new Customer();
            second.setName("Second return customer " + System.nanoTime());
            second.setCategory(CustomerCategory.SMALL_WHOLESALE);
            second.setBalance(new BigDecimal("100"));
            em.persist(second); em.flush();
            return second.getId();
        });
        StockReturnWasteDTO moved = request(fixture, 2);
        moved.setCustomerId(secondId);
        assertNull(race(() -> service.update(fixture.operationId(), moved),
                () -> transactions.createCustomerTransaction(fixture.customerId(), payment(fixture, "5"), null)));
        assertBalance(fixture, "95");
        assertEquals(0, customers.findById(secondId).orElseThrow().getBalance().compareTo(new BigDecimal("80")));
    }

    @Test
    void concurrentUpdatesUseTheLatestReturnQuantity() throws Exception {
        Fixture fixture = create(StockOperationType.RETURN);
        assertNull(race(() -> service.update(fixture.operationId(), request(fixture, 3)),
                () -> service.update(fixture.operationId(), request(fixture, 4))));
        assertEquals(0,BigDecimal.valueOf(4).compareTo( operations.findById(fixture.operationId()).orElseThrow().getQuantity()));
        assertEquals(0, BigDecimal.valueOf(4).compareTo(quantity(fixture)));
        assertBalance(fixture, "60");
    }

    @Test
    void deletingWasteAfterAnUpdateReversesTheLatestQuantityOnce() throws Exception {
        Fixture fixture = create(StockOperationType.WASTE);
        assertNull(race(() -> service.update(fixture.operationId(), request(fixture, 3)),
                () -> service.delete(fixture.operationId())));
        assertFalse(operations.existsById(fixture.operationId()));
        assertEquals(0, BigDecimal.valueOf(10).compareTo(quantity(fixture)));
        assertBalance(fixture, "100");
    }

    @Test
    void twoDeletesReverseTheReturnOnlyOnce() throws Exception {
        Fixture fixture = create(StockOperationType.RETURN);
        Throwable error = race(() -> service.delete(fixture.operationId()),
                () -> service.delete(fixture.operationId()));
        assertInstanceOf(ResourceNotFoundException.class, error);
        assertFalse(operations.existsById(fixture.operationId()));
        assertEquals(0, BigDecimal.valueOf(0).compareTo(quantity(fixture)));
        assertBalance(fixture, "100");
    }

    private Throwable race(Runnable firstAction, Runnable secondAction) throws Exception {
        CountDownLatch changed = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> transaction.execute(ignored -> {
                firstAction.run();
                changed.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("first transaction did not resume"); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new RuntimeException(error); }
                return null;
            }));
            if (!changed.await(5, TimeUnit.SECONDS)) first.get(1, TimeUnit.SECONDS);
            var second = pool.submit(() -> {
                secondStarted.countDown();
                secondAction.run();
            });
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            try { second.get(5, TimeUnit.SECONDS); return null; }
            catch (ExecutionException error) { return error.getCause(); }
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private Fixture create(StockOperationType type) {
        return transaction.execute(ignored -> {
            Warehouse warehouse = new Warehouse();
            warehouse.setName("Concurrent return warehouse " + System.nanoTime());
            em.persist(warehouse);
            Product product = new Product();
            product.setName("Concurrent return product " + System.nanoTime());
            product.setCostPrice(new BigDecimal("5"));
            em.persist(product);
            ProductPrice price = new ProductPrice();
            price.setProduct(product);
            price.setCategory(PriceCategory.SMALL_WHOLESALE);
            price.setPrice(BigDecimal.TEN);
            em.persist(price);
            Customer customer = new Customer();
            customer.setName("Concurrent return customer " + System.nanoTime());
            customer.setCategory(CustomerCategory.SMALL_WHOLESALE);
            customer.setBalance(new BigDecimal("100"));
            em.persist(customer);
            if (type == StockOperationType.WASTE) {
                WarehouseStock stock = new WarehouseStock();
                stock.setWarehouse(warehouse);
                stock.setProduct(product);
                stock.setQuantity(BigDecimal.valueOf(10));
                em.persist(stock);
            }
            em.flush();
            Fixture fixture = new Fixture(null, warehouse.getId(), product.getId(), customer.getId(), type);
            return new Fixture(service.create(request(fixture, 1)).getId(), warehouse.getId(), product.getId(), customer.getId(), type);
        });
    }

    private StockReturnWasteDTO request(Fixture fixture, int quantity) {
        StockReturnWasteDTO dto = new StockReturnWasteDTO();
        dto.setType(fixture.type());
        dto.setProductId(fixture.productId());
        dto.setWarehouseId(fixture.warehouseId());
        dto.setCustomerId(fixture.customerId());
        dto.setQuantity(BigDecimal.valueOf(quantity));
        dto.setOperationDate(LocalDate.now());
        return dto;
    }

    private TransactionDTO payment(Fixture fixture, String amount) {
        TransactionDTO dto = new TransactionDTO();
        dto.setCustomerId(fixture.customerId());
        dto.setType(TransactionType.INCOME);
        dto.setPaymentMethod(PaymentMethod.CASH);
        dto.setAmount(new BigDecimal(amount));
        return dto;
    }

    private BigDecimal quantity(Fixture fixture) {
        return stocks.findByWarehouseIdAndProductId(fixture.warehouseId(), fixture.productId()).orElseThrow().getQuantity();
    }

    private void assertBalance(Fixture fixture, String expected) {
        assertEquals(0, customers.findById(fixture.customerId()).orElseThrow().getBalance()
                .compareTo(new BigDecimal(expected)));
    }

    private record Fixture(Long operationId, Long warehouseId, Long productId,
                           Long customerId, StockOperationType type) {}
}
