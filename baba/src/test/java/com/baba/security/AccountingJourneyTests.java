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
 @Autowired ProductService products;
 @Autowired WarehouseProductCreationService warehouseProducts;
 private static void amount(Object actual,String expected){assertEquals(0,new BigDecimal(expected).compareTo(new BigDecimal(actual.toString())),"wrong amount");}
 @Test void productNamesAreOnlyRestrictedInsideOneWarehouse(){
  String name="Exact Product "+System.nanoTime();
  ProductDTO first=new ProductDTO();first.setName("  "+name.replace(" ", "   ")+"  ");first.setPurchasePrice(BigDecimal.ONE);first.setWholesalePrice(BigDecimal.TEN);
  Long id=products.create(first).getId();
  assertEquals(name,products.getProduct(id).getName());
  products.create(first); // same name globally is allowed; no warehouse yet
  first.setName(name.replace(" ", ""));
  products.update(id,first);
  assertEquals(name.replace(" ", ""),products.getProduct(id).getName());
  ProductDTO different=new ProductDTO();different.setName(name.toLowerCase());different.setPurchasePrice(BigDecimal.ONE);different.setWholesalePrice(BigDecimal.TEN);
  Long otherId=products.create(different).getId();
  different.setName(" "+name);
  Long spacedId=products.create(different).getId();
  assertEquals(name,products.getProduct(spacedId).getName());
  products.create(different);
  products.update(otherId,different); // neither product is in a warehouse yet
  ProductDTO numbered=new ProductDTO();numbered.setPurchasePrice(BigDecimal.ONE);numbered.setWholesalePrice(BigDecimal.TEN);
  numbered.setName("سوفت نمرة 120 "+System.nanoTime());
  Long numberedId=products.create(numbered).getId();
  numbered.setName(numbered.getName().replace("120","140"));
  products.create(numbered);
  numbered.setName(numbered.getName().replace("140","14 0"));
  products.create(numbered);
  numbered.setName(products.getProduct(numberedId).getName());
  products.create(numbered);
  Warehouse warehouse=new Warehouse();warehouse.setName("Exact name warehouse");em.persist(warehouse);em.flush();
  var request=new WarehouseProductCreationService.CreateRequest(name,null,null,null,BigDecimal.ONE,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.ZERO,BigDecimal.ZERO);
  warehouseProducts.create(warehouse.getId(),request); // exists globally, not in this warehouse
  var duplicateError=assertThrows(com.baba.exception.DuplicateResourceException.class,()->warehouseProducts.create(warehouse.getId(),request));
  assertEquals("الصنف موجود بالفعل في هذا المخزن",duplicateError.getMessage());
  String warehouseName="Warehouse Product "+System.nanoTime();
  var created=warehouseProducts.create(warehouse.getId(),new WarehouseProductCreationService.CreateRequest(
      "  "+warehouseName.replace(" ", "   ")+"  ",null,null,null,BigDecimal.ONE,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.ZERO,BigDecimal.ZERO));
  assertEquals(warehouseName,products.getProduct(created.getProductId()).getName());
  warehouseProducts.update(created.getId(),new WarehouseProductCreationService.UpdateRequest(
      " "+warehouseName.replace(" ", "  ")+" ",null,null,null,BigDecimal.ONE,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.ZERO,BigDecimal.ZERO,created.getVersion()));
  assertEquals(warehouseName,products.getProduct(created.getProductId()).getName());
 }
 @Test void dashboardAggregatesPurchasesAndSalesIntoOneCustomerBalance(){
  Map<String,Object> before=dashboard.getSummary();
  Customer customer=new Customer();customer.setName("Dashboard net balance");customer.setCategory(CustomerCategory.BIG_WHOLESALE);em.persist(customer);
  Invoice purchase=new Invoice();purchase.setInvoiceNumber("PUR-AGG-"+System.nanoTime());purchase.setCustomer(customer);purchase.setDirection(InvoiceDirection.PURCHASE);purchase.setType(InvoiceType.BIG_WHOLESALE);purchase.setStatus(InvoiceStatus.CONFIRMED);purchase.setTotal(new BigDecimal("100"));em.persist(purchase);
  Invoice sale=new Invoice();sale.setInvoiceNumber("SALE-AGG-"+System.nanoTime());sale.setCustomer(customer);sale.setDirection(InvoiceDirection.SALE);sale.setType(InvoiceType.BIG_WHOLESALE);sale.setStatus(InvoiceStatus.CONFIRMED);sale.setSubtotal(new BigDecimal("200"));sale.setTotal(new BigDecimal("200"));em.persist(sale);
  Transaction payment=new Transaction();payment.setCustomer(customer);payment.setType(TransactionType.SUPPLIER_PAYMENT);payment.setPaymentMethod(PaymentMethod.CASH);payment.setAmount(new BigDecimal("30"));em.persist(payment);em.flush();
  Map<String,Object> after=dashboard.getSummary();
  amount(new BigDecimal(after.get("outstanding").toString()).subtract(new BigDecimal(before.get("outstanding").toString())),"130");
  amount(new BigDecimal(after.get("totalSales").toString()).subtract(new BigDecimal(before.get("totalSales").toString())),"200");
  amount(new BigDecimal(after.get("totalDisbursed").toString()).subtract(new BigDecimal(before.get("totalDisbursed").toString())),"30");
  int month=LocalDate.now().getMonthValue()-1;
  amount(new BigDecimal(((Map<?,?>)((java.util.List<?>)after.get("monthlySales")).get(month)).get("value").toString())
      .subtract(new BigDecimal(((Map<?,?>)((java.util.List<?>)before.get("monthlySales")).get(month)).get("value").toString())),"200");
 }
 @Test void customerInvoiceCollectionReturnAndStatisticsAgree(){
  Warehouse warehouse=new Warehouse();warehouse.setName("Statistics test warehouse");em.persist(warehouse);
  Product product=new Product();product.setName("Statistics test product");product.setCostPrice(new BigDecimal("10"));em.persist(product);
  WarehouseStock stock=new WarehouseStock();stock.setWarehouse(warehouse);stock.setProduct(product);stock.setQuantity(BigDecimal.valueOf(10));em.persist(stock);
  ProductPrice price=new ProductPrice();price.setProduct(product);price.setCategory(PriceCategory.MEDIUM_WHOLESALE);price.setPrice(new BigDecimal("40"));em.persist(price);em.flush();
  CustomerDTO customerRequest=new CustomerDTO();customerRequest.setName("Statistics test customer");customerRequest.setCategory(CustomerCategory.MEDIUM_WHOLESALE);customerRequest.setHasFixedPrices(false);customerRequest.setBalance(BigDecimal.ZERO);
  CustomerDTO customer=customers.create(customerRequest);
  InvoiceItemDTO item=new InvoiceItemDTO();item.setProductId(product.getId());item.setWarehouseId(warehouse.getId());item.setQuantity(BigDecimal.valueOf(3));item.setDiscount(new BigDecimal("5"));
  InvoiceDTO request=new InvoiceDTO();request.setInvoiceNumber("STAT-TEST-"+System.nanoTime());request.setCustomerId(customer.getId());request.setType(InvoiceType.MEDIUM_WHOLESALE);request.setDirection(InvoiceDirection.SALE);request.setDiscount(new BigDecimal("5"));request.setItems(java.util.List.of(item));
  InvoiceDTO created=invoices.create(request);amount(invoices.getCustomerInvoiceSummary(customer.getId()).get("invoiceTotal"),"0");invoices.confirmInvoice(created.getId());
  amount(created.getSubtotal(),"115");amount(created.getTotal(),"110");
  Map<String,Object> afterSale=dashboard.getSummary();amount(afterSale.get("salesBeforeDiscount"),"120");amount(afterSale.get("totalDiscount"),"10");amount(afterSale.get("totalSales"),"110");amount(afterSale.get("totalPaid"),"0");
  TransactionDTO payment=new TransactionDTO();payment.setType(TransactionType.INCOME);payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);payment.setAmount(new BigDecimal("30"));payment.setInvoiceId(created.getId());
  transactions.createCustomerTransaction(customer.getId(),payment,null);
  amount(dashboard.getSummary().get("totalPaid"),"30");amount(dashboard.getSummary().get("outstanding"),"80");
  StockReturnWasteDTO returned=new StockReturnWasteDTO();returned.setType(StockOperationType.RETURN);returned.setProductId(product.getId());returned.setWarehouseId(warehouse.getId());returned.setCustomerId(customer.getId());returned.setQuantity(BigDecimal.valueOf(1));returned.setOperationDate(LocalDate.now());
  StockReturnWasteDTO operation=returns.create(returned);
  amount(operation.getTotalValue(),"40");assertNull(operation.getInvoiceItemId());
  Map<String,Object> customerSummary=invoices.getCustomerInvoiceSummary(customer.getId());amount(customerSummary.get("invoiceTotal"),"110");amount(customerSummary.get("paidTotal"),"30");amount(customerSummary.get("returnTotal"),"40");assertEquals(1L,((Number)customerSummary.get("returnCount")).longValue());
  amount(customers.getCustomer(customer.getId()).getBalance(),"-70");
  amount(dashboard.getSummary().get("outstanding"),"40");
  assertEquals(0,BigDecimal.ZERO.compareTo(em.find(InvoiceItem.class,created.getItems().get(0).getId()).getReturnedQuantity()));
  assertEquals(0,BigDecimal.valueOf(8).compareTo(em.find(WarehouseStock.class,stock.getId()).getQuantity()));
  StockReturnWasteDTO more=new StockReturnWasteDTO();more.setType(StockOperationType.RETURN);more.setProductId(product.getId());more.setWarehouseId(warehouse.getId());more.setCustomerId(customer.getId());more.setQuantity(BigDecimal.valueOf(3));more.setOperationDate(LocalDate.now());StockReturnWasteDTO extra=returns.create(more);
  assertEquals(0,BigDecimal.valueOf(11).compareTo(em.find(WarehouseStock.class,stock.getId()).getQuantity()));
  StockReturnWasteDTO waste=new StockReturnWasteDTO();waste.setType(StockOperationType.WASTE);waste.setProductId(product.getId());waste.setWarehouseId(warehouse.getId());waste.setQuantity(BigDecimal.valueOf(1));waste.setOperationDate(LocalDate.now());
  StockReturnWasteDTO wasted=returns.create(waste);amount(wasted.getTotalValue(),"10");amount(dashboard.getSummary().get("totalStockLoss"),"10");returns.delete(wasted.getId());amount(dashboard.getSummary().get("totalStockLoss"),"0");

  returns.delete(extra.getId());returns.delete(operation.getId());amount(invoices.getCustomerInvoiceSummary(customer.getId()).get("returnTotal"),"0");
  amount(dashboard.getSummary().get("outstanding"),"80");
 }
 @Test void retailInvoicePaymentsReturnAndWasteAreReflectedInStatistics(){
  Warehouse warehouse=new Warehouse();warehouse.setName("Retail statistics warehouse");em.persist(warehouse);
  Product product=new Product();product.setName("Retail statistics product");product.setCostPrice(new BigDecimal("10"));em.persist(product);
  WarehouseStock stock=new WarehouseStock();stock.setWarehouse(warehouse);stock.setProduct(product);stock.setQuantity(BigDecimal.valueOf(5));em.persist(stock);
  ProductPrice price=new ProductPrice();price.setProduct(product);price.setCategory(PriceCategory.SMALL_WHOLESALE);price.setPrice(new BigDecimal("25"));em.persist(price);em.flush();
  InvoiceItemDTO item=new InvoiceItemDTO();item.setProductId(product.getId());item.setWarehouseId(warehouse.getId());item.setQuantity(BigDecimal.valueOf(2));
  InvoiceDTO sale=new InvoiceDTO();sale.setInvoiceNumber("STAT-RETAIL-"+System.nanoTime());sale.setType(InvoiceType.SMALL_WHOLESALE);sale.setDirection(InvoiceDirection.SALE);sale.setItems(java.util.List.of(item));
  TransactionDTO payment=new TransactionDTO();payment.setType(TransactionType.INCOME);payment.setPaymentMethod(PaymentMethod.CASH);payment.setAmount(new BigDecimal("50"));
  RetailInvoiceRequestDTO retail=new RetailInvoiceRequestDTO();retail.setInvoice(sale);retail.setPayments(java.util.List.of(payment));
  InvoiceDTO created=invoices.createRetailInvoice(retail);assertEquals(InvoiceStatus.CONFIRMED,created.getStatus());amount(created.getTotal(),"50");
  Map<String,Object> before=dashboard.getSummary();amount(before.get("retailSales"),"50");amount(before.get("totalPaid"),"50");amount(before.get("outstanding"),"0");assertEquals(1L,((Number)before.get("retailInvoiceCount")).longValue());
  StockReturnWasteDTO returned=new StockReturnWasteDTO();returned.setType(StockOperationType.RETURN);returned.setProductId(product.getId());returned.setWarehouseId(warehouse.getId());returned.setQuantity(BigDecimal.valueOf(1));returned.setOperationDate(LocalDate.now());
  StockReturnWasteDTO operation=returns.create(returned);amount(operation.getTotalValue(),"25");amount(dashboard.getSummary().get("totalReturns"),"25");assertEquals(0,BigDecimal.valueOf(4).compareTo(em.find(WarehouseStock.class,stock.getId()).getQuantity()));
 }
 @Test void returnCanEnterAnotherWarehouseWithoutChangingTheSaleWarehouse(){
  Warehouse soldFrom=new Warehouse();soldFrom.setName("Return sale warehouse");em.persist(soldFrom);
  Warehouse returnTo=new Warehouse();returnTo.setName("Return destination warehouse");em.persist(returnTo);
  Product product=new Product();product.setName("Cross warehouse return "+System.nanoTime());em.persist(product);
  WarehouseStock stock=new WarehouseStock();stock.setWarehouse(soldFrom);stock.setProduct(product);stock.setQuantity(BigDecimal.valueOf(5));em.persist(stock);
  ProductPrice price=new ProductPrice();price.setProduct(product);price.setCategory(PriceCategory.MEDIUM_WHOLESALE);price.setPrice(new BigDecimal("10"));em.persist(price);em.flush();
  CustomerDTO customerRequest=new CustomerDTO();customerRequest.setName("Cross warehouse customer");customerRequest.setCategory(CustomerCategory.MEDIUM_WHOLESALE);
  Long customerId=customers.create(customerRequest).getId();
  InvoiceItemDTO item=new InvoiceItemDTO();item.setProductId(product.getId());item.setWarehouseId(soldFrom.getId());item.setQuantity(BigDecimal.valueOf(2));
  InvoiceDTO request=new InvoiceDTO();request.setInvoiceNumber("CROSS-RETURN-"+System.nanoTime());request.setCustomerId(customerId);request.setType(InvoiceType.MEDIUM_WHOLESALE);request.setDirection(InvoiceDirection.SALE);request.setItems(java.util.List.of(item));
  InvoiceDTO sale=invoices.create(request);invoices.confirmInvoice(sale.getId());
  StockReturnWasteDTO returned=new StockReturnWasteDTO();returned.setType(StockOperationType.RETURN);returned.setProductId(product.getId());returned.setWarehouseId(returnTo.getId());returned.setCustomerId(customerId);returned.setQuantity(BigDecimal.valueOf(1));returned.setOperationDate(LocalDate.now());
  StockReturnWasteDTO saved=returns.create(returned);em.flush();
  assertEquals(returnTo.getId(),saved.getWarehouseId());
  assertEquals(0,BigDecimal.valueOf(3).compareTo(em.find(WarehouseStock.class,stock.getId()).getQuantity()));
  assertEquals(0,BigDecimal.valueOf(1).compareTo(em.createQuery("select s.quantity from WarehouseStock s where s.warehouse.id=:w and s.product.id=:p",BigDecimal.class).setParameter("w",returnTo.getId()).setParameter("p",product.getId()).getSingleResult()));
  assertEquals(0,BigDecimal.ZERO.compareTo(em.find(InvoiceItem.class,sale.getItems().get(0).getId()).getReturnedQuantity()));
  returned.setQuantity(BigDecimal.valueOf(2));
  returns.create(returned);
  assertEquals(0,BigDecimal.valueOf(3).compareTo(em.createQuery("select s.quantity from WarehouseStock s where s.warehouse.id=:w and s.product.id=:p",BigDecimal.class).setParameter("w",returnTo.getId()).setParameter("p",product.getId()).getSingleResult()));
 }
 @Test void returnsAndWasteDoNotRequirePriorSalesAndReverseOnEditOrDelete(){
  Warehouse source=new Warehouse();source.setName("Unlinked source "+System.nanoTime());em.persist(source);
  Warehouse destination=new Warehouse();destination.setName("Unlinked destination "+System.nanoTime());em.persist(destination);
  Product product=new Product();product.setName("Unlinked product "+System.nanoTime());product.setCostPrice(BigDecimal.TEN);em.persist(product);
  WarehouseStock stock=new WarehouseStock();stock.setWarehouse(source);stock.setProduct(product);stock.setQuantity(BigDecimal.valueOf(5));em.persist(stock);
  ProductPrice price=new ProductPrice();price.setProduct(product);price.setCategory(PriceCategory.MEDIUM_WHOLESALE);price.setPrice(new BigDecimal("20"));em.persist(price);
  Customer customer=new Customer();customer.setName("Unlinked customer "+System.nanoTime());customer.setCategory(CustomerCategory.MEDIUM_WHOLESALE);customer.setBalance(new BigDecimal("200"));em.persist(customer);em.flush();

  StockReturnWasteDTO request=new StockReturnWasteDTO();request.setType(StockOperationType.RETURN);request.setProductId(product.getId());request.setWarehouseId(destination.getId());request.setCustomerId(customer.getId());request.setInvoiceItemId(-1L);request.setQuantity(BigDecimal.valueOf(8));request.setOperationDate(LocalDate.now());
  StockReturnWasteDTO returned=returns.create(request);em.flush();amount(returned.getTotalValue(),"160");assertNull(returned.getInvoiceItemId());amount(customer.getBalance(),"40");
  assertEquals(0,BigDecimal.valueOf(8).compareTo(em.createQuery("select s.quantity from WarehouseStock s where s.warehouse.id=:w and s.product.id=:p",BigDecimal.class).setParameter("w",destination.getId()).setParameter("p",product.getId()).getSingleResult()));
  assertEquals(MovementType.IN,em.find(StockReturnWaste.class,returned.getId()).getMovement().getType());
  request.setInvoiceItemId(null);request.setWarehouseId(source.getId());request.setQuantity(BigDecimal.valueOf(6));
  StockReturnWasteDTO updated=returns.update(returned.getId(),request);em.flush();amount(updated.getTotalValue(),"120");amount(customer.getBalance(),"80");
  assertEquals(0,BigDecimal.valueOf(11).compareTo(stock.getQuantity()));
  returns.delete(returned.getId());amount(customer.getBalance(),"200");assertEquals(0,BigDecimal.valueOf(5).compareTo(stock.getQuantity()));

  request.setType(StockOperationType.WASTE);request.setQuantity(BigDecimal.valueOf(3));
  StockReturnWasteDTO waste=returns.create(request);em.flush();assertEquals(0,BigDecimal.valueOf(2).compareTo(stock.getQuantity()));amount(customer.getBalance(),"140");
  assertEquals(MovementType.OUT,em.find(StockReturnWaste.class,waste.getId()).getMovement().getType());
  request.setQuantity(BigDecimal.valueOf(4));returns.update(waste.getId(),request);em.flush();assertEquals(0,BigDecimal.valueOf(1).compareTo(stock.getQuantity()));amount(customer.getBalance(),"120");
  returns.delete(waste.getId());assertEquals(0,BigDecimal.valueOf(5).compareTo(stock.getQuantity()));amount(customer.getBalance(),"200");
  request.setCustomerId(null);request.setQuantity(BigDecimal.valueOf(2));StockReturnWasteDTO anonymous=returns.create(request);assertEquals(0,BigDecimal.valueOf(3).compareTo(stock.getQuantity()));returns.delete(anonymous.getId());assertEquals(0,BigDecimal.valueOf(5).compareTo(stock.getQuantity()));
  request.setQuantity(BigDecimal.valueOf(6));
  var overWasteError=assertThrows(com.baba.exception.InsufficientStockException.class,()->returns.create(request));
  assertTrue(overWasteError.getMessage().startsWith("الكمية المطلوبة أكبر من المتاحة في المخزن"));
  assertEquals(0,BigDecimal.valueOf(5).compareTo(stock.getQuantity()));
 }
}
