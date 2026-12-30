package com.baba.security;

import com.baba.Service.CustomerService;
import com.baba.Service.TransactionService;
import com.baba.Service.WarehouseStockService;
import com.baba.dto.CustomerDTO;
import com.baba.dto.TransactionDTO;
import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.Invoice;
import com.baba.entity.Product;
import com.baba.entity.Warehouse;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceDirection;
import com.baba.enums.InvoiceStatus;
import com.baba.enums.InvoiceType;
import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import com.baba.exception.BusinessRuleException;
import com.baba.repository.CustomerRepository;
import com.baba.repository.InventoryMovementRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.TransactionRepository;
import com.baba.repository.WarehouseStockRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class CustomerInventoryTransactionFixTests {
    @Autowired CustomerService customers;
    @Autowired CustomerRepository customerRepository;
    @Autowired InvoiceRepository invoiceRepository;
    @Autowired TransactionService transactions;
    @Autowired TransactionRepository transactionRepository;
    @Autowired WarehouseStockService stocks;
    @Autowired WarehouseStockRepository stockRepository;
    @Autowired InventoryMovementRepository movements;
    @Autowired EntityManager em;

    @Test void hidingCustomerPreservesInvoiceAndTransactionAndAllowsRestore() {
        CustomerDTO request = new CustomerDTO();
        request.setName("Archive test customer");
        request.setCategory(CustomerCategory.MEDIUM_WHOLESALE);
        long customerId = customers.create(request).getId();
        Invoice invoice = new Invoice();
        invoice.setCustomer(customerRepository.findById(customerId).orElseThrow());
        invoice.setInvoiceNumber("ARCHIVE-" + System.nanoTime());
        invoice.setType(InvoiceType.MEDIUM_WHOLESALE);
        invoice.setDirection(InvoiceDirection.SALE);
        invoice.setStatus(InvoiceStatus.CONFIRMED);
        invoice.setTotal(BigDecimal.TEN);
        em.persist(invoice);
        TransactionDTO payment = transaction(PaymentMethod.CASH, null);
        payment.setInvoiceId(invoice.getId());
        long transactionId = transactions.createCustomerTransaction(customerId, payment, null).getId();

        customers.delete(customerId);
        em.flush();
        assertFalse(customerRepository.findById(customerId).orElseThrow().isVisible());
        assertTrue(invoiceRepository.existsById(invoice.getId()));
        assertTrue(transactionRepository.existsById(transactionId));
        customers.restore(customerId);
        assertTrue(customerRepository.findById(customerId).orElseThrow().isVisible());
    }

    @Test void warehouseStockCreatesMovementsAndRejectsOnlyDuplicateProductInSameWarehouse() {
        Warehouse warehouse = new Warehouse(); warehouse.setName("Stock test warehouse"); em.persist(warehouse);
        Product product = new Product(); product.setName("Stock test product"); em.persist(product);
        WarehouseStockDTO request = new WarehouseStockDTO();
        request.setWarehouseId(warehouse.getId()); request.setProductId(product.getId()); request.setQuantity(BigDecimal.valueOf(3));
        WarehouseStockDTO saved = stocks.addProductToWarehouse(request);
        assertEquals(0,BigDecimal.valueOf(3).compareTo( saved.getQuantity()));
        assertEquals(1, movements.findByWarehouseId(warehouse.getId()).size());
        WarehouseStockDTO increase = new WarehouseStockDTO();
        increase.setWarehouseId(warehouse.getId()); increase.setProductId(product.getId());
        increase.setVersion(saved.getVersion()); increase.setQuantity(BigDecimal.valueOf(8));
        stocks.updateWarehouseStock(saved.getId(), increase);
        em.flush();
        assertEquals(0,BigDecimal.valueOf(8).compareTo( stockRepository.findById(saved.getId()).orElseThrow().getQuantity()));
        assertEquals(2, movements.findByWarehouseId(warehouse.getId()).size());
        assertThrows(RuntimeException.class, () -> stocks.addProductToWarehouse(request));
        Product negativeProduct = new Product(); negativeProduct.setName("Negative stock product"); em.persist(negativeProduct); em.flush();
        WarehouseStockDTO negative = new WarehouseStockDTO();
        negative.setWarehouseId(warehouse.getId()); negative.setProductId(negativeProduct.getId());
        negative.setQuantity(new BigDecimal("-1.2345")); negative.setLowStockThreshold(new BigDecimal("-2.5"));
        assertEquals(0, new BigDecimal("-1.2345").compareTo(stocks.addProductToWarehouse(negative).getQuantity()));
    }

    @Test void cashAndOtherWalletDetailsAreOptional() {
        TransactionDTO cash = transaction(PaymentMethod.CASH, "stale wallet");
        long id = transactions.createElectronicTransaction(cash, null).getId();
        assertEquals("stale wallet", transactionRepository.findById(id).orElseThrow().getPaymentMethodDetails());
        assertTrue(transactions.getAllElectronicTransactions().stream().anyMatch(row -> row.getId().equals(id)));
        TransactionDTO other = transaction(PaymentMethod.OTHER, null);
        assertNull(transactions.createElectronicTransaction(other, null).getPaymentMethodDetails());
        other.setPaymentMethodDetails("Named wallet");
        assertEquals("Named wallet", transactions.createElectronicTransaction(other, null).getPaymentMethodDetails());
        assertEquals(PaymentMethod.BANK_TRANSFER,
                transactions.createElectronicTransaction(transaction(PaymentMethod.BANK_TRANSFER, null), null).getPaymentMethod());
    }

    private TransactionDTO transaction(PaymentMethod method, String details) {
        TransactionDTO dto = new TransactionDTO();
        dto.setType(TransactionType.INCOME); dto.setPaymentMethod(method);
        dto.setAmount(BigDecimal.TEN); dto.setPaymentMethodDetails(details);
        return dto;
    }
}
