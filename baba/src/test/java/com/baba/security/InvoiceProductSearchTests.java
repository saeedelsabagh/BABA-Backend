package com.baba.security;
import com.baba.Service.InvoiceProductSearchService;
import com.baba.Service.ProductService;
import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.*;
import com.baba.enums.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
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
 @Autowired ProductService products;
 @Test void searchPagesStockAndUsesCorrectSaleAndPurchasePrices(){
  Warehouse w=new Warehouse();w.setName("Search warehouse");em.persist(w);
  Customer c=new Customer();c.setName("Search customer");c.setCategory(CustomerCategory.BIG_WHOLESALE);c.setHasFixedPrices(true);em.persist(c);
  for(int i=0;i<35;i++){
   Product p=new Product();p.setName(String.format("PagingFixture%02d",i));p.setCode("PagingFixture"+i);em.persist(p);
   WarehouseStock stock=new WarehouseStock();stock.setProduct(p);stock.setWarehouse(w);stock.setQuantity(BigDecimal.valueOf(i==34?0:20));em.persist(stock);
   ProductPrice price=new ProductPrice();price.setProduct(p);price.setCategory(PriceCategory.SMALL_WHOLESALE);price.setPrice(new BigDecimal("15"));em.persist(price);
   CustomerPrice cp=new CustomerPrice();cp.setProduct(p);cp.setCustomer(c);cp.setPrice(new BigDecimal("9"));em.persist(cp);
  }
  em.flush();
  assertEquals(25,search.search("",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.SALE,null,0,25).content().size());
  var first=search.search("PagingFixture",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.SALE,null,0,25);
  assertEquals(25,first.content().size());assertTrue(first.hasNext());assertEquals(0,new BigDecimal("15").compareTo(first.content().get(0).unitPrice()));
  var last=search.search("PagingFixture",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.SALE,null,1,25);
  assertEquals(10,last.content().size());assertFalse(last.hasNext());
  var fixed=search.search("PagingFixture",InvoiceType.BIG_WHOLESALE,InvoiceDirection.SALE,c.getId(),0,25);
  assertEquals(25,fixed.content().size());assertEquals(0,new BigDecimal("9").compareTo(fixed.content().get(0).unitPrice()));
  var purchase=search.search("PagingFixture",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.PURCHASE,c.getId(),0,50);
  assertEquals(35,purchase.content().size());assertTrue(purchase.content().stream().anyMatch(p->p.quantity().signum()==0));assertFalse(purchase.hasNext());
 }

 @Test void wholesaleAndRetailPurchasesFindStockWithoutCustomerPrice(){
  Warehouse warehouse=new Warehouse();warehouse.setName("Unrestricted search warehouse");em.persist(warehouse);
  Customer wholesale=new Customer();wholesale.setName("Wholesale search person");wholesale.setCategory(CustomerCategory.BIG_WHOLESALE);wholesale.setHasFixedPrices(true);em.persist(wholesale);
  Customer retail=new Customer();retail.setName("Retail search person");retail.setCategory(CustomerCategory.SMALL_WHOLESALE);em.persist(retail);
  Product product=new Product();product.setName("UnpricedSearchFixture");product.setPurchasePrice(new BigDecimal("7"));product.setWholesalePrice(new BigDecimal("13"));em.persist(product);
  WarehouseStock stock=new WarehouseStock();stock.setProduct(product);stock.setWarehouse(warehouse);stock.setQuantity(BigDecimal.valueOf(0));em.persist(stock);
  ProductPrice wholesalePrice=new ProductPrice();wholesalePrice.setProduct(product);wholesalePrice.setCategory(PriceCategory.MEDIUM_WHOLESALE);wholesalePrice.setPrice(new BigDecimal("13"));em.persist(wholesalePrice);
  em.flush();
  var retailPurchase=search.search("UnpricedSearchFixture",InvoiceType.SMALL_WHOLESALE,InvoiceDirection.PURCHASE,retail.getId(),0,25);
  assertEquals(1,retailPurchase.content().size());assertEquals(0,BigDecimal.valueOf(0).compareTo(retailPurchase.content().get(0).quantity()));
  assertEquals(0,new BigDecimal("7").compareTo(retailPurchase.content().get(0).unitPrice()));
  stock.setQuantity(BigDecimal.valueOf(5));em.flush();
  var wholesaleSale=search.search("UnpricedSearchFixture",InvoiceType.BIG_WHOLESALE,InvoiceDirection.SALE,wholesale.getId(),0,25);
  assertEquals(1,wholesaleSale.content().size());assertEquals(0,new BigDecimal("13").compareTo(wholesaleSale.content().get(0).unitPrice()));
  CustomerPrice fixedPrice=new CustomerPrice();fixedPrice.setCustomer(wholesale);fixedPrice.setProduct(product);fixedPrice.setPrice(new BigDecimal("11"));em.persist(fixedPrice);em.flush();
  assertEquals(0,new BigDecimal("11").compareTo(search.search("UnpricedSearchFixture",InvoiceType.BIG_WHOLESALE,InvoiceDirection.PURCHASE,wholesale.getId(),0,25).content().get(0).unitPrice()));
 }

 @Test void fixedPriceCustomerSeesPricedAndUnpricedStockInBothSearches(){
  Warehouse first=new Warehouse();first.setName("Fixed search first");em.persist(first);
  Warehouse second=new Warehouse();second.setName("Fixed search second");em.persist(second);
  Customer customer=new Customer();customer.setName("Fixed search customer");customer.setCategory(CustomerCategory.BIG_WHOLESALE);customer.setHasFixedPrices(true);em.persist(customer);
  Product special=new Product();special.setName("FixedSearch special");special.setWholesalePrice(new BigDecimal("30"));em.persist(special);
  Product general=new Product();general.setName("FixedSearch general");general.setWholesalePrice(new BigDecimal("20"));em.persist(general);
  Product fallback=new Product();fallback.setName("FixedSearch fallback");fallback.setWholesalePrice(new BigDecimal("17"));em.persist(fallback);
  ProductPrice specialGeneral=new ProductPrice();specialGeneral.setProduct(special);specialGeneral.setCategory(PriceCategory.MEDIUM_WHOLESALE);specialGeneral.setPrice(new BigDecimal("30"));em.persist(specialGeneral);
  ProductPrice generalPrice=new ProductPrice();generalPrice.setProduct(general);generalPrice.setCategory(PriceCategory.MEDIUM_WHOLESALE);generalPrice.setPrice(new BigDecimal("23"));em.persist(generalPrice);
  CustomerPrice specialPrice=new CustomerPrice();specialPrice.setCustomer(customer);specialPrice.setProduct(special);specialPrice.setPrice(new BigDecimal("12"));em.persist(specialPrice);
  stock(first,special,3);stock(first,general,5);stock(second,general,2);stock(second,fallback,4);em.flush();

  List<WarehouseStockDTO> global=products.searchProductsGloballyForInvoice("FixedSearch",InvoiceType.BIG_WHOLESALE,customer.getId());
  assertEquals(4,global.size());
  assertEquals(4,products.searchProductsGloballyForInvoice("Fi xed Search",InvoiceType.BIG_WHOLESALE,customer.getId()).size());
  assertEquals(1,products.searchProductsGloballyForInvoice("FixedSearchspecial",InvoiceType.BIG_WHOLESALE,customer.getId()).size());
  assertEquals(4,search.search("Fi xed Search",InvoiceType.BIG_WHOLESALE,InvoiceDirection.SALE,customer.getId(),0,25).content().size());
  assertEquals(1,search.search("FixedSearchspecial",InvoiceType.BIG_WHOLESALE,InvoiceDirection.SALE,customer.getId(),0,25).content().size());
  assertEquals(4,search.search("Fi xed Search",InvoiceType.BIG_WHOLESALE,InvoiceDirection.PURCHASE,customer.getId(),0,25).content().size());
  assertEquals(1,search.search("FixedSearchspecial",InvoiceType.BIG_WHOLESALE,InvoiceDirection.PURCHASE,customer.getId(),0,25).content().size());
  assertEquals(0,priceFor(global,special.getId()).compareTo(new BigDecimal("12")));
  assertEquals(0,priceFor(global,general.getId()).compareTo(new BigDecimal("23")));
  assertEquals(0,priceFor(global,fallback.getId()).compareTo(new BigDecimal("17")));
  List<WarehouseStockDTO> inFirst=products.searchProductsInWarehouseForInvoice(first.getId(),"FixedSearch",InvoiceType.BIG_WHOLESALE,customer.getId());
  assertEquals(2,products.searchProductsInWarehouseForInvoice(first.getId(),"Fi xed Search",InvoiceType.BIG_WHOLESALE,customer.getId()).size());
  assertEquals(1,products.searchProductsInWarehouseForInvoice(first.getId(),"FixedSearchspecial",InvoiceType.BIG_WHOLESALE,customer.getId()).size());
  List<WarehouseStockDTO> inSecond=products.searchProductsInWarehouseForInvoice(second.getId(),"FixedSearch",InvoiceType.BIG_WHOLESALE,customer.getId());
  assertEquals(2,inFirst.size());assertEquals(2,inSecond.size());
  assertEquals(0,priceFor(inFirst,special.getId()).compareTo(new BigDecimal("12")));
  assertEquals(0,priceFor(inFirst,general.getId()).compareTo(new BigDecimal("23")));
  assertEquals(0,priceFor(inSecond,general.getId()).compareTo(new BigDecimal("23")));
  assertEquals(0,priceFor(inSecond,fallback.getId()).compareTo(new BigDecimal("17")));
 }

 private void stock(Warehouse warehouse,Product product,int quantity){WarehouseStock stock=new WarehouseStock();stock.setWarehouse(warehouse);stock.setProduct(product);stock.setQuantity(BigDecimal.valueOf(quantity));em.persist(stock);}
 private BigDecimal priceFor(List<WarehouseStockDTO> rows,Long productId){return rows.stream().filter(row->row.getProductId().equals(productId)).findFirst().orElseThrow().getUnitPrice();}
}
