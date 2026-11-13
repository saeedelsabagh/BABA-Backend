package com.baba.security;
import com.baba.Service.*;
import com.baba.dto.*;
import com.baba.entity.*;
import com.baba.enums.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest
@Transactional
class AccountingJourneyTests {
 @Autowired EntityManager em;
 @Autowired CustomerService customers;
 @Autowired InvoiceService invoices;
 @Autowired TransactionService transactions;
 @Autowired StockReturnWasteService returns;
 @Autowired DashboardSummaryService dashboard;
 private static void amount(Object actual,String expected){assertEquals(0,new BigDecimal(expected).compareTo(new BigDecimal(actual.toString())),"wrong amount");}
 @Test void customerInvoiceCollectionReturnAndStatisticsAgree(){
  Warehouse warehouse=new Warehouse();warehouse.setName("Statistics test warehouse");em.persist(warehouse);
  Product product=new Product();product.setName("Statistics test product");product.setCostPrice(new BigDecimal("10"));em.persist(product);
  WarehouseStock stock=new WarehouseStock();stock.setWarehouse(warehouse);stock.setProduct(product);stock.setQuantity(10);em.persist(stock);
  ProductPrice price=new ProductPrice();price.setProduct(product);price.setCategory(PriceCategory.MEDIUM_WHOLESALE);price.setPrice(new BigDecimal("40"));em.persist(price);em.flush();
  CustomerDTO customerRequest=new CustomerDTO();customerRequest.setName("Statistics test customer");customerRequest.setCategory(CustomerCategory.MEDIUM_WHOLESALE);customerRequest.setHasFixedPrices(false);customerRequest.setBalance(BigDecimal.ZERO);
  CustomerDTO customer=customers.create(customerRequest);
  InvoiceItemDTO item=new InvoiceItemDTO();item.setProductId(product.getId());item.setWarehouseId(warehouse.getId());item.setQuantity(3);item.setDiscount(new BigDecimal("5"));
  InvoiceDTO request=new InvoiceDTO();request.setInvoiceNumber("STAT-TEST-"+System.nanoTime());request.setCustomerId(customer.getId());request.setType(InvoiceType.MEDIUM_WHOLESALE);request.setDirection(InvoiceDirection.SALE);request.setDiscount(new BigDecimal("5"));request.setItems(java.util.List.of(item));
  InvoiceDTO created=invoices.create(request);amount(invoices.getCustomerInvoiceSummary(customer.getId()).get("invoiceTotal"),"0");invoices.confirmInvoice(created.getId());
  amount(created.getSubtotal(),"115");amount(created.getTotal(),"110");
  Map<String,Object> afterSale=dashboard.getSummary();amount(afterSale.get("salesBeforeDiscount"),"120");amount(afterSale.get("totalDiscount"),"10");amount(afterSale.get("totalSales"),"110");amount(afterSale.get("totalPaid"),"0");
  TransactionDTO payment=new TransactionDTO();payment.setType(TransactionType.INCOME);payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);payment.setAmount(new BigDecimal("30"));payment.setInvoiceId(created.getId());
  transactions.createCustomerTransaction(customer.getId(),payment,null);
  amount(dashboard.getSummary().get("totalPaid"),"30");amount(dashboard.getSummary().get("outstanding"),"80");
  StockReturnWasteDTO returned=new StockReturnWasteDTO();returned.setType(StockOperationType.RETURN);returned.setProductId(product.getId());returned.setWarehouseId(warehouse.getId());returned.setInvoiceItemId(created.getItems().getFirst().getId());returned.setCustomerId(customer.getId());returned.setQuantity(1);returned.setOperationDate(LocalDate.now());
  StockReturnWasteDTO operation=returns.create(returned);
  amount(operation.getTotalValue(),"36.67");
  Map<String,Object> customerSummary=invoices.getCustomerInvoiceSummary(customer.getId());amount(customerSummary.get("invoiceTotal"),"110");amount(customerSummary.get("paidTotal"),"30");amount(customerSummary.get("returnTotal"),"36.67");assertEquals(1L,((Number)customerSummary.get("returnCount")).longValue());
  amount(customers.getCustomer(customer.getId()).getBalance(),"0");
  amount(dashboard.getSummary().get("outstanding"),"43.33");
  assertEquals(1,em.find(InvoiceItem.class,created.getItems().getFirst().getId()).getReturnedQuantity());
  assertEquals(8,em.find(WarehouseStock.class,stock.getId()).getQuantity());
  assertThrows(com.baba.exception.BusinessRuleException.class, () -> { StockReturnWasteDTO tooMany=new StockReturnWasteDTO();tooMany.setType(StockOperationType.RETURN);tooMany.setProductId(product.getId());tooMany.setWarehouseId(warehouse.getId());tooMany.setInvoiceItemId(created.getItems().getFirst().getId());tooMany.setCustomerId(customer.getId());tooMany.setQuantity(3);tooMany.setOperationDate(LocalDate.now());returns.create(tooMany); });
  StockReturnWasteDTO waste=new StockReturnWasteDTO();waste.setType(StockOperationType.WASTE);waste.setProductId(product.getId());waste.setWarehouseId(warehouse.getId());waste.setQuantity(1);waste.setOperationDate(LocalDate.now());
  StockReturnWasteDTO wasted=returns.create(waste);amount(wasted.getTotalValue(),"10");amount(dashboard.getSummary().get("totalStockLoss"),"10");returns.delete(wasted.getId());amount(dashboard.getSummary().get("totalStockLoss"),"0");

  returns.delete(operation.getId());amount(invoices.getCustomerInvoiceSummary(customer.getId()).get("returnTotal"),"0");
  amount(dashboard.getSummary().get("outstanding"),"80");
 }
 @Test void retailInvoicePaymentsReturnAndWasteAreReflectedInStatistics(){
  Warehouse warehouse=new Warehouse();warehouse.setName("Retail statistics warehouse");em.persist(warehouse);
  Product product=new Product();product.setName("Retail statistics product");product.setCostPrice(new BigDecimal("10"));em.persist(product);
  WarehouseStock stock=new WarehouseStock();stock.setWarehouse(warehouse);stock.setProduct(product);stock.setQuantity(5);em.persist(stock);
  ProductPrice price=new ProductPrice();price.setProduct(product);price.setCategory(PriceCategory.SMALL_WHOLESALE);price.setPrice(new BigDecimal("25"));em.persist(price);em.flush();
  InvoiceItemDTO item=new InvoiceItemDTO();item.setProductId(product.getId());item.setWarehouseId(warehouse.getId());item.setQuantity(2);
  InvoiceDTO sale=new InvoiceDTO();sale.setInvoiceNumber("STAT-RETAIL-"+System.nanoTime());sale.setType(InvoiceType.SMALL_WHOLESALE);sale.setDirection(InvoiceDirection.SALE);sale.setItems(java.util.List.of(item));
  TransactionDTO payment=new TransactionDTO();payment.setType(TransactionType.INCOME);payment.setPaymentMethod(PaymentMethod.CASH);payment.setAmount(new BigDecimal("50"));
  RetailInvoiceRequestDTO retail=new RetailInvoiceRequestDTO();retail.setInvoice(sale);retail.setPayments(java.util.List.of(payment));
  InvoiceDTO created=invoices.createRetailInvoice(retail);assertEquals(InvoiceStatus.CONFIRMED,created.getStatus());amount(created.getTotal(),"50");
  Map<String,Object> before=dashboard.getSummary();amount(before.get("retailSales"),"50");amount(before.get("totalPaid"),"50");amount(before.get("outstanding"),"0");assertEquals(1L,((Number)before.get("retailInvoiceCount")).longValue());
  StockReturnWasteDTO returned=new StockReturnWasteDTO();returned.setType(StockOperationType.RETURN);returned.setProductId(product.getId());returned.setWarehouseId(warehouse.getId());returned.setInvoiceItemId(created.getItems().getFirst().getId());returned.setQuantity(1);returned.setOperationDate(LocalDate.now());
  StockReturnWasteDTO operation=returns.create(returned);amount(operation.getTotalValue(),"25");amount(dashboard.getSummary().get("totalReturns"),"25");assertEquals(4,em.find(WarehouseStock.class,stock.getId()).getQuantity());
 }
}