package com.baba.security;

import java.math.BigDecimal;

import com.baba.Service.ExternalManufacturingService;
import com.baba.Service.InventoryMovementService;
import com.baba.dto.ExternalManufacturingLineDTO;
import com.baba.dto.ExternalManufacturingOrderDTO;
import com.baba.dto.InventoryMovementDTO;
import com.baba.entity.Product;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.ExternalManufacturingStatus;
import com.baba.enums.MovementType;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.InsufficientStockException;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.WarehouseStockRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ManufacturingCancellationTests {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transaction;
    @Autowired ExternalManufacturingService manufacturing;
    @Autowired InventoryMovementService movements;
    @Autowired WarehouseStockRepository stocks;
    @Autowired InventoryMovementRepository movementRepository;

    @Test
    void cancellationAndReactivationReverseOnceForActiveAndCompletedOrders() {
        for (ExternalManufacturingStatus initial : new ExternalManufacturingStatus[]{
                ExternalManufacturingStatus.IN_PROGRESS, ExternalManufacturingStatus.COMPLETED}) {
            Fixture fixture = create(initial);
            assertEquals(0, BigDecimal.valueOf(7).compareTo(quantity(fixture.rawStockId())));
            assertEquals(0, BigDecimal.valueOf(2).compareTo(quantity(fixture.outputStockId())));
            int before = movementRepository.findByWarehouseId(fixture.warehouseId()).size();
            manufacturing.updateStatus(fixture.orderId(), ExternalManufacturingStatus.CANCELLED);
            assertEquals(0, BigDecimal.valueOf(10).compareTo(quantity(fixture.rawStockId())));
            assertEquals(0, BigDecimal.valueOf(0).compareTo(quantity(fixture.outputStockId())));
            assertEquals(before + 2, movementRepository.findByWarehouseId(fixture.warehouseId()).size());
            manufacturing.updateStatus(fixture.orderId(), ExternalManufacturingStatus.CANCELLED);
            assertEquals(before + 2, movementRepository.findByWarehouseId(fixture.warehouseId()).size());
            manufacturing.updateStatus(fixture.orderId(), initial);
            assertEquals(0, BigDecimal.valueOf(7).compareTo(quantity(fixture.rawStockId())));
            assertEquals(0, BigDecimal.valueOf(2).compareTo(quantity(fixture.outputStockId())));
            manufacturing.updateStatus(fixture.orderId(), ExternalManufacturingStatus.CANCELLED);
            assertEquals(0, BigDecimal.valueOf(10).compareTo(quantity(fixture.rawStockId())));
            assertEquals(0, BigDecimal.valueOf(0).compareTo(quantity(fixture.outputStockId())));
        }
    }

    @Test
    void cancellationIsRejectedWhenFinishedStockWasAlreadyUsed() {
        Fixture fixture = create(ExternalManufacturingStatus.IN_PROGRESS);
        InventoryMovementDTO used = new InventoryMovementDTO();
        used.setWarehouseId(fixture.warehouseId());
        used.setProductId(fixture.outputProductId());
        used.setType(MovementType.OUT);
        used.setQuantity(BigDecimal.valueOf(1));
        movements.create(used);
        int before = movementRepository.findByWarehouseId(fixture.warehouseId()).size();
        // Cancelling would deduct the 2 received products while only 1
        // remains, so it is rejected and nothing changes.
        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> manufacturing.updateStatus(fixture.orderId(), ExternalManufacturingStatus.CANCELLED));
        assertTrue(error.getMessage().startsWith("الكمية المطلوبة أكبر من المتاحة في المخزن"));
        assertEquals(ExternalManufacturingStatus.IN_PROGRESS, manufacturing.getById(fixture.orderId()).getStatus());
        assertEquals(0, BigDecimal.valueOf(7).compareTo(quantity(fixture.rawStockId())));
        assertEquals(0, BigDecimal.valueOf(1).compareTo(quantity(fixture.outputStockId())));
        assertEquals(before, movementRepository.findByWarehouseId(fixture.warehouseId()).size());
    }

    @Test
    void concurrentStatusChangesWaitForTheOrderLockAndReverseStockOnlyOnce() throws Exception {
        Fixture fixture = create(ExternalManufacturingStatus.IN_PROGRESS);
        int before = movementRepository.findByWarehouseId(fixture.warehouseId()).size();
        CountDownLatch changed = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> transaction.execute(ignored -> {
                manufacturing.updateStatus(fixture.orderId(), ExternalManufacturingStatus.CANCELLED);
                changed.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("first transaction did not resume"); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new RuntimeException(error); }
                return null;
            }));
            assertTrue(changed.await(5, TimeUnit.SECONDS));
            var second = pool.submit(() -> {
                secondStarted.countDown();
                manufacturing.updateStatus(fixture.orderId(), ExternalManufacturingStatus.CANCELLED);
            });
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertEquals(ExternalManufacturingStatus.CANCELLED, manufacturing.getById(fixture.orderId()).getStatus());
            assertEquals(0, BigDecimal.valueOf(10).compareTo(quantity(fixture.rawStockId())));
            assertEquals(0, BigDecimal.valueOf(0).compareTo(quantity(fixture.outputStockId())));
            assertEquals(before + 2, movementRepository.findByWarehouseId(fixture.warehouseId()).size());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private Fixture create(ExternalManufacturingStatus status) {
        return transaction.execute(ignored -> {
            Warehouse warehouse = new Warehouse();
            warehouse.setName("Manufacturing cancel warehouse " + System.nanoTime());
            em.persist(warehouse);
            Product raw = new Product();
            raw.setName("Manufacturing cancel raw " + System.nanoTime());
            em.persist(raw);
            Product output = new Product();
            output.setName("Manufacturing cancel output " + System.nanoTime());
            em.persist(output);
            WarehouseStock stock = new WarehouseStock();
            stock.setWarehouse(warehouse);
            stock.setProduct(raw);
            stock.setQuantity(BigDecimal.valueOf(10));
            em.persist(stock);
            em.flush();
            ExternalManufacturingOrderDTO request = new ExternalManufacturingOrderDTO();
            request.setManufacturer("Factory");
            request.setSourceWarehouseId(warehouse.getId());
            request.setReceivingWarehouseId(warehouse.getId());
            request.setStatus(status);
            ExternalManufacturingLineDTO material = line(raw.getId(), warehouse.getId());
            material.setQuantity(BigDecimal.valueOf(4));
            ExternalManufacturingLineDTO returned = line(raw.getId(), warehouse.getId());
            returned.setQuantity(BigDecimal.valueOf(1));
            ExternalManufacturingLineDTO finished = line(output.getId(), warehouse.getId());
            finished.setReceivedQuantity(BigDecimal.valueOf(2));
            request.setMaterials(java.util.List.of(material));
            request.setReturns(java.util.List.of(returned));
            request.setProducts(java.util.List.of(finished));
            Long orderId = manufacturing.create(request).getId();
            Long outputStockId = stocks.findByWarehouseIdAndProductId(warehouse.getId(), output.getId())
                    .orElseThrow().getId();
            return new Fixture(orderId, warehouse.getId(), stock.getId(), outputStockId, output.getId());
        });
    }

    private ExternalManufacturingLineDTO line(Long productId, Long warehouseId) {
        ExternalManufacturingLineDTO line = new ExternalManufacturingLineDTO();
        line.setProductId(productId);
        line.setWarehouseId(warehouseId);
        return line;
    }

    private BigDecimal quantity(Long stockId) {
        return stocks.findById(stockId).orElseThrow().getQuantity();
    }

    private record Fixture(Long orderId, Long warehouseId, Long rawStockId,
                           Long outputStockId, Long outputProductId) {}
}
