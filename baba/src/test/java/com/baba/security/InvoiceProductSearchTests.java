package com.baba.security;
import com.baba.Service.InvoiceProductSearchService;
import com.baba.entity.*;
import com.baba.enums.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest
@TestPropertySource(properties="spring.datasource.url=jdbc:h2:mem:invoice_product_search_tests;MODE=MySQL;DB_CLOSE_DELAY=-1")
@Transactional
class InvoiceProductSearchTests {
 @Autowired EntityManager em;
 @Autowired InvoiceProductSearchService search;
 @Test void searchPagesStockAndUsesCorrectSaleAndPurchasePrices(){
  Warehouse w=new Warehouse();w.setName("Search warehouse");em.persist(w);
  Customer c=new Customer();c.setName("Search customer");c.setCategory(CustomerCategory.BIG_WHOLESALE);c.setHasFixedPrices(true);em.persist(c);
  for(int i=0;i<35;i++){
   Product p=new Product();p.setName(String.format("PagingFixture%02d",i));p.setCode("PagingFixture"+i);em.persist(p);
   WarehouseStock stock=new WarehouseStock();stock.setProduct(p);stock.setWarehouse(w);stock.setQuantity(i==34?0:20);em.persist(stock);
   ProductPrice price=new ProductPrice();price.setProduct(p);price.setCategory(PriceCategory.SMALL_WHOLESALE);price.setPrice(new BigDecimal("15"));em.persist(price);
   CustomerPrice cp=new CustomerPrice();cp.setProduct(p);cp.setCustomer(c);cp.setPrice(new BigDecimal("9"));em.persist(cp);
  }
  em.flush();
  assertTrue(search.search("",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.SALE,null,0,25).content().isEmpty());
  var first=search.search("PagingFixture",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.SALE,null,0,25);
  assertEquals(25,first.content().size());assertTrue(first.hasNext());assertEquals(0,new BigDecimal("15").compareTo(first.content().getFirst().unitPrice()));
  var last=search.search("PagingFixture",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.SALE,null,1,25);
  assertEquals(9,last.content().size());assertFalse(last.hasNext());
  var fixed=search.search("PagingFixture",InvoiceType.BIG_WHOLESALE,InvoiceDirection.SALE,c.getId(),0,25);
  assertEquals(25,fixed.content().size());assertEquals(0,new BigDecimal("9").compareTo(fixed.content().getFirst().unitPrice()));
  var purchase=search.search("PagingFixture",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.PURCHASE,c.getId(),0,50);
  assertEquals(35,purchase.content().size());assertTrue(purchase.content().stream().anyMatch(p->p.quantity()==0));assertFalse(purchase.hasNext());
 }
}
