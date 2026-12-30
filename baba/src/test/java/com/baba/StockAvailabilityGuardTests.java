package com.baba;

import com.baba.Service.*;
import com.baba.dto.*;
import com.baba.entity.Warehouse;
import com.baba.entity.WarehouseStock;
import com.baba.enums.*;
import com.baba.exception.GlobalExceptionHandler;
import com.baba.exception.InsufficientStockException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The one remaining stock rule: a net outgoing quantity must not exceed
 * the quantity actually available in that warehouse. Equality and
 * fractional quantities below one are allowed; negative/zero outgoing
 * quantities are not rejected; edits/cancellations are judged by their
 * net difference.
 */
@SpringBootTest
@Transactional
class StockAvailabilityGuardTests {
    @Autowired EntityManager em;
    @Autowired WarehouseService warehouses;
    @Autowired WarehouseProductCreationService warehouseProducts;
    @Autowired InvoiceService invoices;
    @Autowired InventoryMovementService movements;
    @Autowired StockReturnWasteService returns;
    @Autowired ExternalManufacturingService manufacturing;

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static void amount(BigDecimal actual, String expected) {
        assertNotNull(actual);
        assertEquals(0, bd(expected).compareTo(actual),
                "expected " + expected + " but was " + actual);
    }

    private Warehouse warehouse(String name) {
        WarehouseDTO dto = new WarehouseDTO();
        dto.setName(name + " " + System.nanoTime());
        return em.find(Warehouse.class, warehouses.create(dto).getId());
    }

    /** Creates a product+stock row with the given quantity; returns stock DTO. */
    private WarehouseStockDTO item(Warehouse warehouse, String name, String quantity) {
        return warehouseProducts.create(warehouse.getId(),
                new WarehouseProductCreationService.CreateRequest(
                        name, null, null, null,
                        bd("5"), bd("10"), bd("12"), bd(quantity), null));
    }

    private BigDecimal stockQuantity(Long stockId) {
        em.flush();
        return em.find(WarehouseStock.class, stockId).getQuantity();
    }

    private InvoiceItemDTO line(Long productId, Long warehouseId, String quantity) {
        InvoiceItemDTO item = new InvoiceItemDTO();
        item.setProductId(productId);
        item.setWarehouseId(warehouseId);
        item.setQuantity(bd(quantity));
        item.setUnitPrice(bd("10"));
        return item;
    }

    private InvoiceDTO invoice(InvoiceDirection direction, InvoiceType type,
                               InvoiceItemDTO... items) {
        InvoiceDTO invoice = new InvoiceDTO();
        invoice.setDirection(direction);
        invoice.setType(type);
        invoice.setItems(List.of(items));
        return invoice;
    }

    private InventoryMovementDTO movement(Long productId, Long warehouseId,
                                          MovementType type, String quantity) {
        InventoryMovementDTO dto = new InventoryMovementDTO();
        dto.setProductId(productId);
        dto.setWarehouseId(warehouseId);
        dto.setType(type);
        dto.setQuantity(bd(quantity));
        return dto;
    }

    private StockReturnWasteDTO operation(Long productId, Long warehouseId,
                                          StockOperationType type, String quantity) {
        StockReturnWasteDTO dto = new StockReturnWasteDTO();
        dto.setType(type);
        dto.setProductId(productId);
        dto.setWarehouseId(warehouseId);
        dto.setQuantity(bd(quantity));
        dto.setOperationDate(LocalDate.now());
        return dto;
    }

    private ExternalManufacturingLineDTO material(Long productId, Long warehouseId,
                                                  String quantity) {
        ExternalManufacturingLineDTO line = new ExternalManufacturingLineDTO();
        line.setProductId(productId);
        line.setWarehouseId(warehouseId);
        line.setQuantity(bd(quantity));
        return line;
    }

    private ExternalManufacturingOrderDTO order(Long warehouseId,
                                                ExternalManufacturingLineDTO... materials) {
        ExternalManufacturingOrderDTO dto = new ExternalManufacturingOrderDTO();
        dto.setManufacturer("Factory");
        dto.setSourceWarehouseId(warehouseId);
        dto.setReceivingWarehouseId(warehouseId);
        dto.setMaterials(List.of(materials));
        return dto;
    }

    private static void assertInsufficient(InsufficientStockException error,
                                           String requested, String available) {
        assertTrue(error.getMessage().startsWith(
                        "الكمية المطلوبة أكبر من المتاحة في المخزن"),
                error.getMessage());
        amount(error.getRequestedQuantity(), requested);
        amount(error.getAvailableQuantity(), available);
    }

    @Test
    void quarterQuantityIsSavedAsIsAndSellingExactlyTheAvailableQuantityWorks() {
        Warehouse warehouse = warehouse("quarter");
        WarehouseStockDTO created = item(warehouse, "ربع كيلو", "0.25");
        amount(created.getQuantity(), "0.25");
        amount(stockQuantity(created.getId()), "0.25");

        invoices.create(invoice(InvoiceDirection.SALE, InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "0.25")));
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void tinyFractionalQuantityBelowOneIsAllowedExactly() {
        Warehouse warehouse = warehouse("tiny");
        WarehouseStockDTO created = item(warehouse, "tiny", "0.0000123");
        amount(stockQuantity(created.getId()), "0.0000123");

        movements.create(movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "0.0000123"));
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void sameNameInAnotherWarehouseIsIndependent() {
        Warehouse first = warehouse("first");
        Warehouse second = warehouse("second");
        WarehouseStockDTO inFirst = item(first, "نفس الاسم", "0.25");
        WarehouseStockDTO inSecond = item(second, "نفس الاسم", "10");
        assertNotEquals(inFirst.getProductId(), inSecond.getProductId());

        // Selling from the second warehouse does not touch the first.
        invoices.create(invoice(InvoiceDirection.SALE, InvoiceType.SMALL_WHOLESALE,
                line(inSecond.getProductId(), second.getId(), "5")));
        amount(stockQuantity(inFirst.getId()), "0.25");
        amount(stockQuantity(inSecond.getId()), "5");
    }

    @Test
    void saleAboveAvailableIsRejectedAndStockIsUnchanged() {
        Warehouse warehouse = warehouse("sale-over");
        WarehouseStockDTO created = item(warehouse, "صنف البيع", "0.25");

        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> invoices.create(invoice(InvoiceDirection.SALE,
                        InvoiceType.SMALL_WHOLESALE,
                        line(created.getProductId(), warehouse.getId(), "0.26"))));
        assertInsufficient(error, "0.26", "0.25");
        assertTrue(error.getMessage().contains("صنف البيع"), error.getMessage());
        amount(stockQuantity(created.getId()), "0.25");
    }

    @Test
    void wholesaleAndRetailSalesAboveAvailableAreRejected() {
        Warehouse warehouse = warehouse("wholesale-over");
        WarehouseStockDTO created = item(warehouse, "جملة", "1");

        assertThrows(InsufficientStockException.class,
                () -> invoices.create(invoice(InvoiceDirection.SALE,
                        InvoiceType.BIG_WHOLESALE,
                        line(created.getProductId(), warehouse.getId(), "2"))));
        amount(stockQuantity(created.getId()), "1");

        RetailInvoiceRequestDTO retail = new RetailInvoiceRequestDTO();
        retail.setInvoice(invoice(InvoiceDirection.SALE, InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "2")));
        retail.setPayments(List.of());
        assertThrows(InsufficientStockException.class,
                () -> invoices.createRetailInvoice(retail));
        amount(stockQuantity(created.getId()), "1");
    }

    @Test
    void duplicateInvoiceLinesAreSummedBeforeComparing() {
        Warehouse warehouse = warehouse("duplicate-lines");
        WarehouseStockDTO created = item(warehouse, "مكرر", "1");

        // Each line alone fits; together they exceed the available 1.
        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> invoices.create(invoice(InvoiceDirection.SALE,
                        InvoiceType.SMALL_WHOLESALE,
                        line(created.getProductId(), warehouse.getId(), "0.6"),
                        line(created.getProductId(), warehouse.getId(), "0.6"))));
        assertInsufficient(error, "1.2", "1");
        amount(stockQuantity(created.getId()), "1");
    }

    @Test
    void duplicateInvoiceLinesSummingToExactlyAvailableWork() {
        Warehouse warehouse = warehouse("duplicate-equal");
        WarehouseStockDTO created = item(warehouse, "مكرر مساوي", "1");

        invoices.create(invoice(InvoiceDirection.SALE, InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "0.5"),
                line(created.getProductId(), warehouse.getId(), "0.5")));
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void negativeAndZeroOutgoingQuantitiesAreNotRejected() {
        Warehouse warehouse = warehouse("negative-out");
        WarehouseStockDTO created = item(warehouse, "سالب", "0");

        // Negative sale quantity adds stock; zero changes nothing.
        invoices.create(invoice(InvoiceDirection.SALE, InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "-0.5")));
        amount(stockQuantity(created.getId()), "0.5");
        invoices.create(invoice(InvoiceDirection.SALE, InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "0")));
        movements.create(movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "-0.25"));
        amount(stockQuantity(created.getId()), "0.75");
        returns.create(operation(created.getProductId(), warehouse.getId(),
                StockOperationType.WASTE, "-0.25"));
        amount(stockQuantity(created.getId()), "1");
    }

    @Test
    void movementOutAboveAvailableIsRejectedAndEqualWorks() {
        Warehouse warehouse = warehouse("movement-out");
        WarehouseStockDTO created = item(warehouse, "حركة", "0.25");

        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> movements.create(movement(created.getProductId(), warehouse.getId(),
                        MovementType.OUT, "1")));
        assertInsufficient(error, "1", "0.25");
        amount(stockQuantity(created.getId()), "0.25");

        movements.create(movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "0.25"));
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void movementEditIsJudgedByNetDifference() {
        Warehouse warehouse = warehouse("movement-edit");
        WarehouseStockDTO created = item(warehouse, "تعديل حركة", "4");
        InventoryMovementDTO out = movements.create(movement(
                created.getProductId(), warehouse.getId(), MovementType.OUT, "4"));
        amount(stockQuantity(created.getId()), "0");

        // Re-saving the same outgoing quantity is not blocked.
        InventoryMovementDTO same = movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "4");
        same.setNotes("same quantity");
        movements.update(out.getId(), same);
        amount(stockQuantity(created.getId()), "0");

        // Increasing it needs more than the available zero.
        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> movements.update(out.getId(), movement(
                        created.getProductId(), warehouse.getId(), MovementType.OUT, "5")));
        assertInsufficient(error, "1", "0");
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void deletingIncomingMovementAboveAvailableIsRejectedDeletingOutgoingWorks() {
        Warehouse warehouse = warehouse("movement-delete");
        WarehouseStockDTO created = item(warehouse, "حذف حركة", "0");
        InventoryMovementDTO in = movements.create(movement(
                created.getProductId(), warehouse.getId(), MovementType.IN, "10"));
        InventoryMovementDTO out = movements.create(movement(
                created.getProductId(), warehouse.getId(), MovementType.OUT, "10"));
        amount(stockQuantity(created.getId()), "0");

        assertThrows(InsufficientStockException.class,
                () -> movements.delete(in.getId()));
        amount(stockQuantity(created.getId()), "0");

        movements.delete(out.getId());
        amount(stockQuantity(created.getId()), "10");
        movements.delete(in.getId());
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void wasteAboveAvailableIsRejectedAndEqualWorks() {
        Warehouse warehouse = warehouse("waste");
        WarehouseStockDTO created = item(warehouse, "هالك", "0.25");

        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> returns.create(operation(created.getProductId(), warehouse.getId(),
                        StockOperationType.WASTE, "1")));
        assertInsufficient(error, "1", "0.25");
        amount(stockQuantity(created.getId()), "0.25");

        returns.create(operation(created.getProductId(), warehouse.getId(),
                StockOperationType.WASTE, "0.25"));
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void wasteEditIsJudgedByNetDifferenceAndReturnDeleteIsChecked() {
        Warehouse warehouse = warehouse("waste-edit");
        WarehouseStockDTO created = item(warehouse, "تعديل هالك", "4");
        StockReturnWasteDTO waste = returns.create(operation(
                created.getProductId(), warehouse.getId(), StockOperationType.WASTE, "4"));
        amount(stockQuantity(created.getId()), "0");

        returns.update(waste.getId(), operation(created.getProductId(), warehouse.getId(),
                StockOperationType.WASTE, "4"));
        amount(stockQuantity(created.getId()), "0");

        assertThrows(InsufficientStockException.class,
                () -> returns.update(waste.getId(), operation(
                        created.getProductId(), warehouse.getId(),
                        StockOperationType.WASTE, "5")));
        amount(stockQuantity(created.getId()), "0");

        // Deleting a return deducts; with zero available it is rejected.
        StockReturnWasteDTO returned = returns.create(operation(
                created.getProductId(), warehouse.getId(), StockOperationType.RETURN, "3"));
        movements.create(movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "3"));
        assertThrows(InsufficientStockException.class,
                () -> returns.delete(returned.getId()));
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void manufacturingDispatchAboveAvailableIsRejectedAggregated() {
        Warehouse warehouse = warehouse("manufacturing-over");
        WarehouseStockDTO created = item(warehouse, "خامة", "1");

        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> manufacturing.create(order(warehouse.getId(),
                        material(created.getProductId(), warehouse.getId(), "0.6"),
                        material(created.getProductId(), warehouse.getId(), "0.6"))));
        assertInsufficient(error, "1.2", "1");
        amount(stockQuantity(created.getId()), "1");
    }

    @Test
    void manufacturingDispatchExactlyAvailableAndEditNetDifference() {
        Warehouse warehouse = warehouse("manufacturing-equal");
        WarehouseStockDTO created = item(warehouse, "خامة مساوية", "0.25");
        ExternalManufacturingOrderDTO saved = manufacturing.create(order(warehouse.getId(),
                material(created.getProductId(), warehouse.getId(), "0.25")));
        amount(stockQuantity(created.getId()), "0");

        // Re-saving the same dispatched quantity is not blocked.
        manufacturing.update(saved.getId(), order(warehouse.getId(),
                material(created.getProductId(), warehouse.getId(), "0.25")));
        amount(stockQuantity(created.getId()), "0");

        // Increasing the dispatch beyond availability is rejected.
        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> manufacturing.update(saved.getId(), order(warehouse.getId(),
                        material(created.getProductId(), warehouse.getId(), "0.5"))));
        assertInsufficient(error, "0.25", "0");
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void manufacturingReactivationDispatchAboveAvailableIsRejected() {
        Warehouse warehouse = warehouse("manufacturing-reactivate");
        WarehouseStockDTO created = item(warehouse, "خامة إعادة", "10");
        ExternalManufacturingOrderDTO saved = manufacturing.create(order(warehouse.getId(),
                material(created.getProductId(), warehouse.getId(), "4")));
        amount(stockQuantity(created.getId()), "6");

        manufacturing.updateStatus(saved.getId(), ExternalManufacturingStatus.CANCELLED);
        amount(stockQuantity(created.getId()), "10");

        movements.create(movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "8"));
        amount(stockQuantity(created.getId()), "2");

        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> manufacturing.updateStatus(saved.getId(),
                        ExternalManufacturingStatus.IN_PROGRESS));
        assertInsufficient(error, "4", "2");
        amount(stockQuantity(created.getId()), "2");
        assertEquals(ExternalManufacturingStatus.CANCELLED,
                manufacturing.getById(saved.getId()).getStatus());
    }

    @Test
    void invoiceEditIsJudgedByNetDifference() {
        Warehouse warehouse = warehouse("invoice-edit");
        WarehouseStockDTO created = item(warehouse, "تعديل فاتورة", "0.25");
        InvoiceDTO sale = invoices.create(invoice(InvoiceDirection.SALE,
                InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "0.25")));
        amount(stockQuantity(created.getId()), "0");

        // Same quantity edit passes even though current stock is zero.
        InvoiceDTO same = invoices.getInvoice(sale.getId());
        invoices.updateInvoice(sale.getId(), same);
        amount(stockQuantity(created.getId()), "0");

        // Increasing the sale needs more than the available zero.
        InvoiceDTO bigger = invoices.getInvoice(sale.getId());
        bigger.getItems().get(0).setQuantity(bd("0.5"));
        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> invoices.updateInvoice(sale.getId(), bigger));
        assertInsufficient(error, "0.25", "0");
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void cancellingSaleReturnsStockAndCancellingUsedPurchaseIsRejected() {
        Warehouse warehouse = warehouse("invoice-cancel");
        WarehouseStockDTO created = item(warehouse, "إلغاء", "5");
        InvoiceDTO sale = invoices.create(invoice(InvoiceDirection.SALE,
                InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "5")));
        amount(stockQuantity(created.getId()), "0");
        invoices.cancelInvoice(sale.getId());
        amount(stockQuantity(created.getId()), "5");

        InvoiceDTO purchase = invoices.create(invoice(InvoiceDirection.PURCHASE,
                InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "5")));
        amount(stockQuantity(created.getId()), "10");
        movements.create(movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "10"));
        amount(stockQuantity(created.getId()), "0");

        InsufficientStockException error = assertThrows(InsufficientStockException.class,
                () -> invoices.cancelInvoice(purchase.getId()));
        assertInsufficient(error, "5", "0");
        amount(stockQuantity(created.getId()), "0");
        assertNotEquals(InvoiceStatus.CANCELLED,
                invoices.getInvoice(purchase.getId()).getStatus());
    }

    @Test
    void deletingSaleWithUsedReturnIsJudgedByCombinedNet() {
        Warehouse warehouse = warehouse("invoice-delete-net");
        WarehouseStockDTO created = item(warehouse, "حذف بصافي", "10");
        InvoiceDTO sale = invoices.create(invoice(InvoiceDirection.SALE,
                InvoiceType.SMALL_WHOLESALE,
                line(created.getProductId(), warehouse.getId(), "10")));
        amount(stockQuantity(created.getId()), "0");

        StockReturnWasteDTO returned = operation(created.getProductId(), warehouse.getId(),
                StockOperationType.RETURN, "10");
        returned.setInvoiceItemId(sale.getItems().get(0).getId());
        returns.create(returned);
        amount(stockQuantity(created.getId()), "10");

        movements.create(movement(created.getProductId(), warehouse.getId(),
                MovementType.OUT, "10"));
        amount(stockQuantity(created.getId()), "0");

        // Deleting the return alone would deduct 10 from zero, but the
        // sale reversal returns 10: combined net is zero, so it passes.
        invoices.deleteInvoice(sale.getId());
        amount(stockQuantity(created.getId()), "0");
    }

    @Test
    void handlerShowsArabicMessageAsIsWithConflictStatus() {
        InsufficientStockException error = new InsufficientStockException(
                7L, 3L, "صنف", "مخزن", bd("0.5"), bd("0.25"));
        var response = new GlobalExceptionHandler()
                .handleInsufficientStock(error, new MockHttpServletRequest());
        assertEquals(409, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertEquals(error.getMessage(), response.getBody().message());
        assertTrue(response.getBody().message().startsWith(
                "الكمية المطلوبة أكبر من المتاحة في المخزن"));
    }
}
