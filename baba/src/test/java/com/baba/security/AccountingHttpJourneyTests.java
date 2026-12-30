package com.baba.security;
import com.baba.entity.*;
import com.baba.enums.*;
import com.baba.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.net.URI;import java.net.http.*;import java.math.BigDecimal;import java.time.LocalDate;import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties="spring.datasource.url=jdbc:h2:mem:accounting_http_tests;MODE=MySQL;DB_CLOSE_DELAY=-1")
class AccountingHttpJourneyTests {
 @Autowired Environment env; @Autowired EntityManager em; @Autowired TransactionTemplate tx;
 @Autowired UserRepository users; @Autowired PasswordEncoder passwords; @Autowired JwtService jwt;
 private final HttpClient http=HttpClient.newHttpClient();private final JsonMapper json=JsonMapper.builder().build();
 private HttpResponse<String> call(String token,String method,String path,String body,String type)throws Exception{
  var b=HttpRequest.newBuilder(URI.create("http://localhost:"+env.getProperty("local.server.port")+path)).header("Authorization","Bearer "+token);
  if(type!=null)b.header("Content-Type",type);
  return http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
 }
 private JsonNode ok(String token,String method,String path,String body,String type,int expected)throws Exception{
  var r=call(token,method,path,body,type);assertEquals(expected,r.statusCode(),path+": "+r.body());return r.body().isBlank()?null:json.readTree(r.body());
 }
 private static BigDecimal dec(JsonNode n,String key){return new BigDecimal(n.get(key).asText());}
 private static void amount(BigDecimal actual,String expected){assertEquals(0,actual.compareTo(new BigDecimal(expected)));}
 @Test void httpCreateEditDeleteAndStatisticsMatchSourceRecords()throws Exception{
  var admin=users.saveAndFlush(new User("Accounting HTTP admin","accounting-http@example.test",passwords.encode("Admin123"),Role.ADMIN));String token=jwt.issue(admin);
  Long[] ids=tx.execute(status->{Warehouse w=new Warehouse();w.setName("HTTP audit warehouse");em.persist(w);Product p=new Product();p.setName("HTTP audit product");p.setCostPrice(new BigDecimal("10"));em.persist(p);WarehouseStock stock=new WarehouseStock();stock.setProduct(p);stock.setWarehouse(w);stock.setQuantity(BigDecimal.valueOf(10));em.persist(stock);ProductPrice price=new ProductPrice();price.setProduct(p);price.setCategory(PriceCategory.MEDIUM_WHOLESALE);price.setPrice(new BigDecimal("40"));em.persist(price);em.flush();return new Long[]{w.getId(),p.getId(),stock.getId()};});
  JsonNode base=ok(token,"GET","/api/dashboard/summary",null,null,200);
  String customerJson="{\"name\":\"HTTP Audit customer\",\"category\":\"MEDIUM_WHOLESALE\",\"hasFixedPrices\":false,\"balance\":0}";
  JsonNode customer=ok(token,"POST","/api/customers",customerJson,"application/json",201);long customerId=customer.get("id").asLong();
  String invoiceJson="{\"invoiceNumber\":\"HTTP-AUDIT-"+System.nanoTime()+"\",\"customerId\":"+customerId+",\"type\":\"MEDIUM_WHOLESALE\",\"direction\":\"SALE\",\"discount\":5,\"items\":[{\"productId\":"+ids[1]+",\"warehouseId\":"+ids[0]+",\"quantity\":3,\"discount\":5}]}";
  JsonNode invoice=ok(token,"POST","/api/invoices",invoiceJson,"application/json",201);long invoiceId=invoice.get("id").asLong(),itemId=invoice.get("items").get(0).get("id").asLong();
  amount(dec(invoice,"total"),"110");
  amount(dec(ok(token,"GET","/api/customers/"+customerId+"/invoices/summary",null,null,200),"invoiceTotal"),"0");
  ok(token,"POST","/api/invoices/"+invoiceId+"/confirm",null,null,200);
  JsonNode afterInvoice=ok(token,"GET","/api/dashboard/summary",null,null,200);
  amount(dec(afterInvoice,"totalSales").subtract(dec(base,"totalSales")),"110");
  amount(dec(afterInvoice,"salesBeforeDiscount").subtract(dec(base,"salesBeforeDiscount")),"120");
  amount(dec(afterInvoice,"totalDiscount").subtract(dec(base,"totalDiscount")),"10");
  String boundary="BabaTestBoundary";String payment="{\"type\":\"INCOME\",\"paymentMethod\":\"BANK_TRANSFER\",\"amount\":30,\"invoiceId\":"+invoiceId+"}";
  String multipart="--"+boundary+"\r\nContent-Disposition: form-data; name=\"transaction\"\r\nContent-Type: application/json\r\n\r\n"+payment+"\r\n--"+boundary+"--\r\n";
  JsonNode transaction=ok(token,"POST","/api/customers/"+customerId+"/transactions",multipart,"multipart/form-data; boundary="+boundary,201);long transactionId=transaction.get("id").asLong();
  JsonNode afterPayment=ok(token,"GET","/api/dashboard/summary",null,null,200);amount(dec(afterPayment,"totalPaid").subtract(dec(base,"totalPaid")),"30");
  amount(dec(afterPayment,"totalReceived").subtract(dec(base,"totalReceived")),"30");
  String extraReceipt="--"+boundary+"\r\nContent-Disposition: form-data; name=\"transaction\"\r\nContent-Type: application/json\r\n\r\n{\"type\":\"INCOME\",\"paymentMethod\":\"CASH\",\"amount\":10}\r\n--"+boundary+"--\r\n";
  long receiptId=ok(token,"POST","/api/customers/"+customerId+"/transactions",extraReceipt,"multipart/form-data; boundary="+boundary,201).get("id").asLong();
  JsonNode afterReceipt=ok(token,"GET","/api/dashboard/summary",null,null,200);
  amount(dec(afterReceipt,"totalReceived").subtract(dec(afterPayment,"totalReceived")),"10");
  amount(dec(afterReceipt,"outstanding").subtract(dec(afterPayment,"outstanding")),"-10");
  String extraPayment=extraReceipt.replace("\"INCOME\"","\"EXPENSE\"").replace("\"amount\":10", "\"amount\":5");
  long paymentId=ok(token,"POST","/api/customers/"+customerId+"/transactions",extraPayment,"multipart/form-data; boundary="+boundary,201).get("id").asLong();
  JsonNode afterExpense=ok(token,"GET","/api/dashboard/summary",null,null,200);
  amount(dec(afterExpense,"totalDisbursed").subtract(dec(afterPayment,"totalDisbursed")),"5");
  amount(dec(afterExpense,"cashDifference").subtract(dec(afterPayment,"cashDifference")),"5");
  amount(dec(afterExpense,"outstanding").subtract(dec(afterPayment,"outstanding")),"-5");
  ok(token,"DELETE","/api/customers/"+customerId+"/transactions/"+paymentId,null,null,204);
  ok(token,"DELETE","/api/customers/"+customerId+"/transactions/"+receiptId,null,null,204);
  String returnJson="{\"type\":\"RETURN\",\"productId\":"+ids[1]+",\"warehouseId\":"+ids[0]+",\"customerId\":"+customerId+",\"quantity\":1,\"operationDate\":\""+LocalDate.now()+"\"}";
  JsonNode returned=ok(token,"POST","/api/returns-waste",returnJson,"application/json",201);long returnId=returned.get("id").asLong();amount(dec(returned,"totalValue"),"40");assertTrue(returned.get("invoiceItemId").isNull());
  JsonNode summary=ok(token,"GET","/api/dashboard/summary",null,null,200);amount(dec(summary,"outstanding").subtract(dec(base,"outstanding")),"40");
  JsonNode customerSummary=ok(token,"GET","/api/customers/"+customerId+"/invoices/summary",null,null,200);amount(dec(customerSummary,"returnTotal"),"40");assertEquals(1,customerSummary.get("returnCount").asInt());
  JsonNode page=ok(token,"GET","/api/invoices/page?customerId="+customerId+"&status=CONFIRMED",null,null,200);assertEquals(1,page.get("totalElements").asInt());
  ok(token,"DELETE","/api/returns-waste/"+returnId,null,null,204);
  ok(token,"DELETE","/api/customers/"+customerId+"/transactions/"+transactionId,null,null,204);
  ok(token,"DELETE","/api/invoices/"+invoiceId,null,null,204);
  JsonNode finalSummary=ok(token,"GET","/api/dashboard/summary",null,null,200);amount(dec(finalSummary,"totalSales").subtract(dec(base,"totalSales")),"0");amount(dec(finalSummary,"totalPaid").subtract(dec(base,"totalPaid")),"0");
  String unlinked="--"+boundary+"\r\nContent-Disposition: form-data; name=\"transaction\"\r\nContent-Type: application/json\r\n\r\n{\"type\":\"INCOME\",\"paymentMethod\":\"CASH\",\"amount\":100}\r\n--"+boundary+"--\r\n";
  long unlinkedId=ok(token,"POST","/api/customers/"+customerId+"/transactions",unlinked,"multipart/form-data; boundary="+boundary,201).get("id").asLong();
  ok(token,"DELETE","/api/customers/"+customerId+"/transactions/"+unlinkedId,null,null,204);
  String unsupported=unlinked.replace("\"INCOME\"", "\"CUSTOMER_PAYMENT\"");
  assertEquals(400,call(token,"POST","/api/customers/"+customerId+"/transactions",unsupported,"multipart/form-data; boundary="+boundary).statusCode());
 }
}
