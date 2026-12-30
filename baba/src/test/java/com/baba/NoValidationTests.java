package com.baba;

import com.baba.Service.*;
import com.baba.dto.*;
import com.baba.entity.*;
import com.baba.enums.*;
import com.baba.exception.DuplicateResourceException;
import jakarta.persistence.Column;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class NoValidationTests {
    @Autowired EntityManager em;
    @Autowired WarehouseService warehouses;
    @Autowired WarehouseProductCreationService warehouseProducts;
    @Autowired WarehouseStockService stocks;
    @Autowired ProductService products;
    @Autowired ProductPriceService productPrices;
    @Autowired CustomerService customers;
    @Autowired CustomerPriceService customerPrices;
    @Autowired InvoiceService invoices;
    @Autowired TransactionService transactions;
    @Autowired ReceiptService receipts;
    @Autowired InventoryMovementService movements;
    @Autowired StockReturnWasteService returns;
    @Autowired ExternalManufacturingService manufacturing;

    private static void amount(BigDecimal actual, String expected) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private Warehouse warehouse(String name) {
        WarehouseDTO dto = new WarehouseDTO();
        dto.setName(name);
        dto.setAddress("x".repeat(5000));
        return em.find(Warehouse.class, warehouses.create(dto).getId());
    }

    @Test
    void emptyLongDuplicateWarehouseAndCustomerValuesAreAccepted() {
        Warehouse first = warehouse("");
        Warehouse second = warehouse("");
        Warehouse longName = warehouse("مخزن " + "x".repeat(5000));
        assertNotEquals(first.getId(), second.getId());
        assertEquals(5005, longName.getName().length());

        CustomerDTO customer = new CustomerDTO();
        customer.setName("");
        customer.setPhone("1".repeat(1000));
        customer.setAddress("y".repeat(5000));
        customer.setCategory(null);
        customer.setBalance(new BigDecimal("-123.456789"));
        CustomerDTO saved = customers.create(customer);
        assertEquals("", saved.getName());
        assertEquals(CustomerCategory.SMALL_WHOLESALE, saved.getCategory());
        amount(saved.getBalance(), "-123.456789");

        CustomerDTO longCustomer = new CustomerDTO();
        longCustomer.setName("عميل " + "z".repeat(5000));
        longCustomer.setBalance(null);
        assertEquals(5005, customers.create(longCustomer).getName().length());
    }

    @Test
    void productNameIsOnlyRestrictedInsideTheSameWarehouse() {
        Warehouse first = warehouse("first");
        Warehouse second = warehouse("second");
        var request = new WarehouseProductCreationService.CreateRequest(
                "  صنف   مكرر  ", "", "code-" + "x".repeat(1000), "d".repeat(5000),
                new BigDecimal("-10.1256789"), new BigDecimal("10.1256789"),
                new BigDecimal("0.0000123"), new BigDecimal("-1.23456789"),
                new BigDecimal("-2.3456789"));
        WarehouseStockDTO created = warehouseProducts.create(first.getId(), request);
        amount(created.getQuantity(), "-1.23456789");
        amount(created.getLowStockThreshold(), "-2.3456789");
        ProductDTO product = products.getProduct(created.getProductId());
        assertEquals("صنف مكرر", product.getName());
        amount(product.getPurchasePrice(), "-10.1256789");
        amount(product.getWholesalePrice(), "10.1256789");

        // Same exact name in another warehouse: independent product.
        WarehouseStockDTO otherWarehouse = warehouseProducts.create(second.getId(), request);
        assertNotEquals(created.getProductId(), otherWarehouse.getProductId());

        // Same exact name (after space cleanup) in the same warehouse: the only rejection.
        var duplicate = new WarehouseProductCreationService.CreateRequest(
                "صنف مكرر", null, null, null, null, null, null, null, null);
        DuplicateResourceException error = assertThrows(DuplicateResourceException.class,
                () -> warehouseProducts.create(first.getId(), duplicate));
        assertEquals("الصنف موجود بالفعل في هذا المخزن", error.getMessage());

        // Adding the same productId to the same warehouse is also rejected with the same message.
        WarehouseStockDTO sameProduct = new WarehouseStockDTO();
        sameProduct.setWarehouseId(first.getId());
        sameProduct.setProductId(created.getProductId());
        sameProduct.setQuantity(BigDecimal.ZERO);
        assertEquals("الصنف موجود بالفعل في هذا المخزن",
                assertThrows(DuplicateResourceException.class,
                        () -> stocks.addProductToWarehouse(sameProduct)).getMessage());

        // Renaming a product into a name already present in one of its warehouses is rejected.
        var rename = new WarehouseProductCreationService.CreateRequest(
                "اسم آخر", null, null, null, null, null, null, BigDecimal.ZERO, null);
        WarehouseStockDTO another = warehouseProducts.create(first.getId(), rename);
        ProductDTO renameDto = new ProductDTO();
        renameDto.setName(" صنف   مكرر ");
        assertThrows(DuplicateResourceException.class,
                () -> products.update(another.getProductId(), renameDto));

        // Empty and very long product names/prices are accepted outside a warehouse.
        ProductDTO empty = new ProductDTO();
        empty.setName("");
        empty.setPurchasePrice(null);
        empty.setWholesalePrice(new BigDecimal("-0.0000001"));
        assertEquals("", products.create(empty).getName());
        ProductDTO longProduct = new ProductDTO();
        longProduct.setName("p".repeat(5000));
        assertEquals(5000, products.create(longProduct).getName().length());
    }

    @Test
    void pricesAcceptEmptyZeroNegativeAndManyDecimals() {
        Warehouse warehouse = warehouse("prices");
        var created = warehouseProducts.create(warehouse.getId(),
                new WarehouseProductCreationService.CreateRequest("سعر", null, null, null,
                        null, null, null, null, null));
        ProductPriceDTO price = new ProductPriceDTO();
        price.setProductId(created.getProductId());
        price.setCategory(null);
        price.setPrice(new BigDecimal("-10.1256789"));
        amount(productPrices.create(price).getPrice(), "-10.1256789");

        CustomerDTO customerDto = new CustomerDTO();
        customerDto.setName("زبون");
        customerDto.setCategory(CustomerCategory.SMALL_WHOLESALE);
        CustomerDTO customer = customers.create(customerDto);
        CustomerPriceDTO customerPrice = new CustomerPriceDTO();
        customerPrice.setCustomerId(customer.getId());
        customerPrice.setProductId(created.getProductId());
        customerPrice.setPrice(null);
        amount(customerPrices.create(customerPrice).getPrice(), "0");
        customerPrice.setPrice(new BigDecimal("1.23456789"));
        // update path with many decimals
        var saved = customerPrices.getCustomerPrices(customer.getId()).get(0);
        amount(customerPrices.update(saved.getId(), customerPrice).getPrice(), "1.23456789");
    }

    @Test
    void invoicesAcceptEmptyNegativeAndOverDiscountValues() {
        Warehouse warehouse = warehouse("invoice");
        var created = warehouseProducts.create(warehouse.getId(),
                new WarehouseProductCreationService.CreateRequest("فاتورة", null, null, null,
                        new BigDecimal("5.123456"), new BigDecimal("10.1256789"),
                        // Stock covers the negative purchase quantity below,
                        // whose stock deduction must fit the available quantity.
                        new BigDecimal("12.3456789"), new BigDecimal("3.2345"), null));

        InvoiceDTO empty = new InvoiceDTO();
        empty.setInvoiceNumber("");
        empty.setItems(null);
        empty.setDiscount(new BigDecimal("-3.456789"));
        InvoiceDTO savedEmpty = invoices.create(empty);
        amount(savedEmpty.getTotal(), "3.456789");
        InvoiceDTO duplicateNumber = new InvoiceDTO();
        duplicateNumber.setInvoiceNumber("");
        invoices.create(duplicateNumber);

        InvoiceItemDTO item = new InvoiceItemDTO();
        item.setProductId(created.getProductId());
        item.setWarehouseId(warehouse.getId());
        item.setQuantity(new BigDecimal("-2.3456789"));
        item.setUnitPrice(new BigDecimal("-10.1256789"));
        item.setDiscount(new BigDecimal("1000.123456"));
        item.setNotes("n".repeat(5000));
        InvoiceDTO invoice = new InvoiceDTO();
        invoice.setInvoiceNumber("");
        invoice.setType(InvoiceType.BIG_WHOLESALE); // no customer: allowed
        invoice.setDirection(InvoiceDirection.PURCHASE);
        invoice.setDiscount(new BigDecimal("-50.123456"));
        invoice.setNotes("i".repeat(5000));
        invoice.setItems(List.of(item));
        InvoiceDTO saved = invoices.create(invoice);
        // gross = (-2.3456789)*(-10.1256789); line = gross - 1000.123456; total = line + 50.123456
        BigDecimal expected = new BigDecimal("-2.3456789").multiply(new BigDecimal("-10.1256789"))
                .subtract(new BigDecimal("1000.123456")).add(new BigDecimal("50.123456"));
        assertEquals(0, expected.compareTo(saved.getTotal()));
        em.flush();
        WarehouseStock stock = em.find(WarehouseStock.class, created.getId());
        amount(stock.getQuantity(), "0.8888211"); // 3.2345 + (-2.3456789) purchase

        // Retail payments need not equal the total, may be negative/empty.
        InvoiceItemDTO retailItem = new InvoiceItemDTO();
        retailItem.setProductId(created.getProductId());
        retailItem.setWarehouseId(warehouse.getId());
        // Negative outgoing quantity adds stock and stays accepted even
        // though the current stock is negative (a positive outgoing
        // quantity above the available quantity is now rejected).
        retailItem.setQuantity(new BigDecimal("-0.0000123"));
        retailItem.setUnitPrice(new BigDecimal("10.1256789"));
        InvoiceDTO retail = new InvoiceDTO();
        retail.setItems(List.of(retailItem));
        TransactionDTO payment = new TransactionDTO();
        payment.setType(TransactionType.EXPENSE);
        payment.setAmount(new BigDecimal("-999.123456"));
        RetailInvoiceRequestDTO retailRequest = new RetailInvoiceRequestDTO();
        retailRequest.setInvoice(retail);
        retailRequest.setPayments(List.of(payment));
        assertNotNull(invoices.createRetailInvoice(retailRequest).getId());
        RetailInvoiceRequestDTO noPayments = new RetailInvoiceRequestDTO();
        noPayments.setInvoice(new InvoiceDTO());
        noPayments.setPayments(List.of());
        assertNotNull(invoices.createRetailInvoice(noPayments).getId());
    }

    @Test
    void transactionsReceiptsMovementsReturnsAndManufacturingAcceptFreeValues() {
        Warehouse warehouse = warehouse("free");
        var created = warehouseProducts.create(warehouse.getId(),
                new WarehouseProductCreationService.CreateRequest("حر", null, null, null,
                        new BigDecimal("-4.123456"), new BigDecimal("-6.123456"),
                        new BigDecimal("-7.123456"), new BigDecimal("1.2345"), null));
        CustomerDTO customerDto = new CustomerDTO();
        customerDto.setName("");
        CustomerDTO customer = customers.create(customerDto);

        TransactionDTO transaction = new TransactionDTO();
        transaction.setType(null);
        transaction.setPaymentMethod(PaymentMethod.OTHER);
        transaction.setPaymentMethodDetails("");
        transaction.setAmount(new BigDecimal("-10.1256789"));
        transaction.setReference("r".repeat(5000));
        transaction.setNotes("t".repeat(5000));
        TransactionDTO savedTransaction = transactions.createCustomerTransaction(customer.getId(), transaction, null);
        amount(savedTransaction.getAmount(), "-10.1256789");
        amount(customers.getCustomer(customer.getId()).getBalance(), "10.1256789");

        ReceiptDTO receipt = new ReceiptDTO();
        receipt.setReceiptNumber("");
        receipt.setCustomerId(customer.getId());
        receipt.setAmount(new BigDecimal("-1.23456789"));
        receipt.setPaymentMethod(null);
        receipt.setNotes("x".repeat(5000));
        amount(receipts.create(receipt).getAmount(), "-1.23456789");
        receipts.create(receipt); // duplicate empty receipt number allowed

        InventoryMovementDTO movement = new InventoryMovementDTO();
        movement.setProductId(created.getProductId());
        movement.setWarehouseId(warehouse.getId());
        movement.setType(MovementType.ADJUSTMENT);
        // A negative ADJUSTMENT deducts, so it must fit the available
        // 1.2345; many-decimal fractional deductions remain accepted.
        movement.setQuantity(new BigDecimal("-0.123456"));
        movement.setNotes("m".repeat(5000));
        movements.create(movement);
        em.flush();
        amount(em.find(WarehouseStock.class, created.getId()).getQuantity(), "1.111044");

        StockReturnWasteDTO waste = new StockReturnWasteDTO();
        waste.setType(null);
        waste.setProductId(created.getProductId());
        waste.setWarehouseId(warehouse.getId());
        waste.setCustomerId(customer.getId());
        waste.setQuantity(new BigDecimal("100.123456")); // far more than sold/stock
        waste.setOperationDate(null);
        waste.setReferenceNumber("ref-" + "x".repeat(5000));
        waste.setNotes("w".repeat(5000));
        StockReturnWasteDTO savedReturn = returns.create(waste);
        assertEquals(StockOperationType.RETURN, savedReturn.getType());
        em.flush();
        amount(em.find(WarehouseStock.class, created.getId()).getQuantity(), "101.2345");

        ExternalManufacturingLineDTO material = new ExternalManufacturingLineDTO();
        material.setProductId(created.getProductId());
        material.setWarehouseId(warehouse.getId());
        material.setQuantity(new BigDecimal("-1.23456789"));
        material.setNotes("a".repeat(5000));
        ExternalManufacturingLineDTO product = new ExternalManufacturingLineDTO();
        product.setProductId(created.getProductId());
        product.setWarehouseId(warehouse.getId());
        product.setReceivedQuantity(new BigDecimal("-2.3456789"));
        product.setExpectedQuantity(new BigDecimal("3.456789"));
        ExternalManufacturingLineDTO returned = new ExternalManufacturingLineDTO();
        returned.setProductId(created.getProductId());
        returned.setWarehouseId(warehouse.getId());
        returned.setQuantity(new BigDecimal("999.123456")); // more than sent
        returned.setDate("not-a-date");
        ExternalManufacturingOrderDTO order = new ExternalManufacturingOrderDTO();
        order.setManufacturer("");
        order.setSourceWarehouseId(warehouse.getId());
        order.setReceivingWarehouseId(warehouse.getId());
        order.setWastageQuantity(new BigDecimal("-0.123456789"));
        order.setNotes("o".repeat(5000));
        order.setMaterials(List.of(material, material)); // duplicate lines allowed
        order.setProducts(List.of(product));
        order.setReturns(List.of(returned));
        ExternalManufacturingOrderDTO savedOrder = manufacturing.create(order);
        assertEquals("", savedOrder.getManufacturer());
        amount(savedOrder.getWastageQuantity(), "-0.123456789");

        ExternalManufacturingOrderDTO emptyOrder = new ExternalManufacturingOrderDTO();
        emptyOrder.setSourceWarehouseId(warehouse.getId());
        assertNotNull(manufacturing.create(emptyOrder).getId());
    }

    @Test
    void dtoBeanValidationNoLongerRejectsFreeValues() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        ProductDTO product = new ProductDTO();
        product.setName("");
        product.setPurchasePrice(new BigDecimal("-10.1256789"));
        assertTrue(validator.validate(product).isEmpty());
        InvoiceDTO invoice = new InvoiceDTO();
        invoice.setDiscount(new BigDecimal("-1.23456789"));
        invoice.setItems(List.of());
        assertTrue(validator.validate(invoice).isEmpty());
        TransactionDTO transaction = new TransactionDTO();
        transaction.setAmount(new BigDecimal("-1.23456789"));
        transaction.setNotes("x".repeat(5000));
        assertTrue(validator.validate(transaction).isEmpty());
    }

    @Test
    void everyBigDecimalEntityColumnUsesWidePrecision() throws Exception {
        List<Class<?>> entities = List.of(Customer.class, CustomerPrice.class,
                ExternalManufacturingMaterial.class, ExternalManufacturingOrder.class,
                ExternalManufacturingProduct.class, ExternalManufacturingReturn.class,
                InventoryMovement.class, Invoice.class, InvoiceItem.class, Product.class,
                ProductPrice.class, Receipt.class, StockReturnWaste.class, Transaction.class,
                WarehouseStock.class);
        int checked = 0;
        for (Class<?> entity : entities) {
            for (Field field : entity.getDeclaredFields()) {
                if (field.getType() != BigDecimal.class) continue;
                Column column = field.getAnnotation(Column.class);
                assertNotNull(column, entity.getSimpleName() + "." + field.getName());
                boolean wide = (column.precision() == 30 && column.scale() == 10)
                        || column.columnDefinition().contains("decimal(30,10)");
                assertTrue(wide, entity.getSimpleName() + "." + field.getName());
                checked++;
            }
        }
        assertTrue(checked >= 30, "checked=" + checked);
    }
}
