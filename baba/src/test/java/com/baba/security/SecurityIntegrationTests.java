package com.baba.security;
import java.math.BigDecimal;
import com.baba.Service.RegistrationCodeService;
import com.baba.entity.User;
import com.baba.enums.Role;
import com.baba.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityIntegrationTests {
 @Autowired Environment env; @Autowired UserRepository users; @Autowired RegistrationCodeRepository codes;
 @Autowired CustomerRepository customers; @Autowired InvoiceRepository invoices; @Autowired TransactionRepository transactionRows;
 @Autowired com.baba.Service.TransactionService transactionService;
 @Autowired jakarta.persistence.EntityManager privacyEntities;
 @Autowired org.springframework.transaction.support.TransactionTemplate privacyTransaction;
 @Autowired PasswordEncoder passwords; @Autowired JwtService jwt;
 private final HttpClient http=HttpClient.newHttpClient();private final JsonMapper json=JsonMapper.builder().build();
 private HttpResponse<String> call(String method,String path,String token,Object body)throws Exception{
  var req=HttpRequest.newBuilder(URI.create("http://localhost:"+env.getProperty("local.server.port")+path));
  if(token!=null)req.header("Authorization","Bearer "+token);
  if(token==null&&!List.of("GET","HEAD","OPTIONS").contains(method)){
   var csrf=http.send(HttpRequest.newBuilder(URI.create("http://localhost:"+env.getProperty("local.server.port")+"/api/auth/csrf")).GET().build(),HttpResponse.BodyHandlers.ofString());
   req.header("X-CSRF-TOKEN",json.readTree(csrf.body()).get("token").asText());
   req.header("Cookie",String.join("; ",csrf.headers().allValues("Set-Cookie").stream().map(v->v.split(";",2)[0]).toList()));
  }
  if(body!=null)req.header("Content-Type","application/json");
  req.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
  return http.send(req.build(),HttpResponse.BodyHandlers.ofString());
 }
 @Test void manufacturingRequestsAcceptLongNestedNotes()throws Exception{
  String admin=jwt.issue(users.findByEmail("admin@example.test").orElseThrow());
  String longNote="x".repeat(5000);
  long warehouseId=body(call("POST","/api/warehouses",admin,Map.of("name",""))).get("id").asLong();
  long productId=body(call("POST","/api/products",admin,Map.of("name",""))).get("id").asLong();
  var line=Map.of("productId",productId,"warehouseId",warehouseId,"quantity",new BigDecimal("-1.2345"),
   "receivedQuantity",new BigDecimal("2.3456"),"notes",longNote);
  var payload=Map.of("manufacturer","","notes",longNote,"wastageQuantity",new BigDecimal("-0.12345"),
   "materials",List.of(line),"products",List.of(line),"returns",List.of(line));
  var created=call("POST","/api/external-manufacturing",admin,payload);
  assertEquals(201,created.statusCode(),created.body());
  long orderId=body(created).get("id").asLong();
  var updated=call("PUT","/api/external-manufacturing/"+orderId,admin,payload);
  assertEquals(200,updated.statusCode(),updated.body());
 }
 @Test void manufacturingStockMovementsCannotBeEditedOrDeletedDirectly()throws Exception{
  String admin=jwt.issue(users.findByEmail("admin@example.test").orElseThrow());
  long[] ids=privacyTransaction.execute(status->{
   var product=new com.baba.entity.Product();product.setName("Manufacturing movement product "+System.nanoTime());privacyEntities.persist(product);
   var warehouse=new com.baba.entity.Warehouse();warehouse.setName("Manufacturing movement warehouse "+System.nanoTime());privacyEntities.persist(warehouse);
   var outgoing=new com.baba.entity.InventoryMovement();outgoing.setProduct(product);outgoing.setWarehouse(warehouse);
   outgoing.setType(com.baba.enums.MovementType.OUT);outgoing.setQuantity(BigDecimal.valueOf(1));outgoing.setNotes("أمر تصنيع MO-2026-001 - صرف خامة");privacyEntities.persist(outgoing);
   var incoming=new com.baba.entity.InventoryMovement();incoming.setProduct(product);incoming.setWarehouse(warehouse);
   incoming.setType(com.baba.enums.MovementType.IN);incoming.setQuantity(BigDecimal.valueOf(1));incoming.setNotes("أمر تصنيع MO-2026-001 - استلام منتج");privacyEntities.persist(incoming);
   privacyEntities.flush();return new long[]{outgoing.getId(),incoming.getId(),product.getId(),warehouse.getId()};
  });
  for(long movementId:List.of(ids[0],ids[1])){
   var body=Map.of("productId",ids[2],"warehouseId",ids[3],"type","IN","quantity",1);
   assertEquals(400,call("PUT","/api/inventory-movements/"+movementId,admin,body).statusCode());
   assertEquals(400,call("DELETE","/api/inventory-movements/"+movementId,admin,null).statusCode());
  }
 }
 @Test void purchasePaymentsAndSalesWithSamePersonNetCorrectly()throws Exception{
  var adminUser=users.saveAndFlush(new User("Net admin","net-admin@example.test",passwords.encode("Admin123"),Role.ADMIN));
  String admin=jwt.issue(adminUser);
  long personId=body(call("POST","/api/customers",admin,Map.of("name","DUAL-ROLE-PERSON","category","BIG_WHOLESALE","hasFixedPrices",true))).get("id").asLong();
  long warehouseId=body(call("POST","/api/warehouses",admin,Map.of("name","NET-WAREHOUSE"))).get("id").asLong();
  long productId=body(call("POST","/api/products",admin,Map.of("name","NET-PRODUCT","purchasePrice",5,"wholesalePrice",10))).get("id").asLong();
  assertEquals(201,call("POST","/api/customer-prices",admin,Map.of("customerId",personId,"productId",productId,"price",10)).statusCode());
  var item=Map.of("productId",productId,"warehouseId",warehouseId,"quantity",10,"discount",0);
  var purchase=call("POST","/api/invoices",admin,Map.of("invoiceNumber","PUR-NET-TEST","customerId",personId,
    "type","BIG_WHOLESALE","direction","PURCHASE","discount",0,"items",List.of(item)));
  assertEquals(201,purchase.statusCode(),purchase.body());
  assertEquals("CONFIRMED",body(purchase).get("status").asText());
  long purchaseId=body(purchase).get("id").asLong();
  assertEquals(200,call("POST","/api/invoices/"+purchaseId+"/confirm",admin,null).statusCode());
  var supplierPayment=new com.baba.dto.TransactionDTO();
  supplierPayment.setType(com.baba.enums.TransactionType.EXPENSE);
  supplierPayment.setPaymentMethod(com.baba.enums.PaymentMethod.CASH);
  supplierPayment.setAmount(new java.math.BigDecimal("20"));
  supplierPayment.setInvoiceId(purchaseId);
  transactionService.createCustomerTransaction(personId,supplierPayment,null);
  var saleItem=Map.of("productId",productId,"warehouseId",warehouseId,"quantity",4,"discount",0);
  var sale=call("POST","/api/invoices",admin,Map.of("invoiceNumber","INV-NET-TEST","customerId",personId,
    "type","BIG_WHOLESALE","direction","SALE","discount",0,"items",List.of(saleItem)));
  assertEquals(201,sale.statusCode(),sale.body());
  assertEquals("DRAFT",body(sale).get("status").asText());
  long saleId=body(sale).get("id").asLong();
  assertEquals(200,call("POST","/api/invoices/"+saleId+"/confirm",admin,null).statusCode());
  var customerPayment=new com.baba.dto.TransactionDTO();
  customerPayment.setType(com.baba.enums.TransactionType.INCOME);
  customerPayment.setPaymentMethod(com.baba.enums.PaymentMethod.CASH);
  customerPayment.setAmount(new java.math.BigDecimal("15"));
  customerPayment.setInvoiceId(saleId);
  transactionService.createCustomerTransaction(personId,customerPayment,null);
  var ledger=body(call("GET","/api/customers/"+personId+"/ledger",admin,null));
  assertEquals(4,ledger.size());
  assertEquals(0,ledger.get(3).get("balance").decimalValue().compareTo(new java.math.BigDecimal("-55")));
  var payments=body(call("GET","/api/invoices/payment-summary",admin,null));
  assertEquals(20,payments.get(String.valueOf(purchaseId)).asInt());
  assertEquals(15,payments.get(String.valueOf(saleId)).asInt());
  var invoicePage=body(call("GET","/api/invoices/page?customerId="+personId+"&status=CONFIRMED",admin,null)).get("content");
  assertEquals(2,invoicePage.size());
  for(var row:invoicePage){
   assertEquals(row.get("id").asLong()==purchaseId ? 20 : 15,row.get("paid").asInt());
  }
  var invalid=new com.baba.dto.TransactionDTO();
  invalid.setType(com.baba.enums.TransactionType.CUSTOMER_PAYMENT);
  invalid.setPaymentMethod(com.baba.enums.PaymentMethod.CASH);
  invalid.setAmount(new java.math.BigDecimal("1"));
  invalid.setInvoiceId(purchaseId);
  var mismatched=transactionService.createCustomerTransaction(personId,invalid,null);
  transactionService.deleteCustomerTransaction(personId,mismatched.getId());
  var unlinkedPayment=new com.baba.dto.TransactionDTO();
  unlinkedPayment.setType(com.baba.enums.TransactionType.EXPENSE);
  unlinkedPayment.setPaymentMethod(com.baba.enums.PaymentMethod.CASH);
  unlinkedPayment.setAmount(new java.math.BigDecimal("10"));
  transactionService.createCustomerTransaction(personId,unlinkedPayment,null);
  var nextSale=call("POST","/api/invoices",admin,Map.of("invoiceNumber","INV-NET-TEST-2","customerId",personId,
    "type","BIG_WHOLESALE","direction","SALE","discount",0,"items",List.of(Map.of("productId",productId,"warehouseId",warehouseId,"quantity",1,"discount",0))));
  assertEquals(201,nextSale.statusCode(),nextSale.body());
  assertEquals(200,call("POST","/api/invoices/"+body(nextSale).get("id").asLong()+"/confirm",admin,null).statusCode());
  var nextPayment=new com.baba.dto.TransactionDTO();
  nextPayment.setType(com.baba.enums.TransactionType.INCOME);
  nextPayment.setPaymentMethod(com.baba.enums.PaymentMethod.CASH);
  nextPayment.setAmount(new java.math.BigDecimal("5"));
  transactionService.createCustomerTransaction(personId,nextPayment,null);
  var chronological=body(call("GET","/api/customers/"+personId+"/ledger",admin,null));
  assertEquals(7,chronological.size());
  assertEquals("TRANSACTION",chronological.get(4).get("kind").asText());
  assertEquals("INVOICE",chronological.get(5).get("kind").asText());
  assertEquals("TRANSACTION",chronological.get(6).get("kind").asText());
  assertEquals(0,chronological.get(4).get("balance").decimalValue().compareTo(new java.math.BigDecimal("-45")));
  assertEquals(0,chronological.get(5).get("balance").decimalValue().compareTo(new java.math.BigDecimal("-35")));
  assertEquals(0,chronological.get(6).get("balance").decimalValue().compareTo(new java.math.BigDecimal("-40")));
  var latestPage=body(call("GET","/api/customers/"+personId+"/ledger/page?page=0&size=2",admin,null));
  assertEquals(7,latestPage.get("totalElements").asInt());
  assertEquals(2,latestPage.get("content").size());
  assertTrue(latestPage.get("hasNext").asBoolean());
  assertEquals(0,latestPage.get("currentBalance").decimalValue().compareTo(new java.math.BigDecimal("-40")));
  assertEquals("INVOICE",latestPage.get("content").get(0).get("kind").asText());
  var olderPage=body(call("GET","/api/customers/"+personId+"/ledger/page?page=1&size=2",admin,null));
  assertEquals("TRANSACTION",olderPage.get("content").get(1).get("kind").asText());
 }
 private JsonNode body(HttpResponse<String> r){return json.readTree(r.body());}
 private Map<String,String> registration(String email,String code){return Map.of("name","Worker","email",email,"password","Work1234","code",code);}
 private JsonNode createCode(String admin,String label)throws Exception{
  var response=call("POST","/api/admin/registration-codes",admin,Map.of("label",label));assertEquals(201,response.statusCode(),response.body());return body(response);
 }
 @Test void adminCanHideAndRestoreCustomerWhileWorkerCannotDeleteAndStockEndpointAcceptsPathWarehouse()throws Exception{
  var administrator=users.saveAndFlush(new User("Fix admin","fix-admin@example.test",passwords.encode("Admin123"),Role.ADMIN));
  var employee=users.saveAndFlush(new User("Fix worker","fix-worker@example.test",passwords.encode("Work1234"),Role.EMPLOYEE));
  String admin=jwt.issue(administrator),worker=jwt.issue(employee);
  long customerId=body(call("POST","/api/customers",admin,Map.of("name","ARCHIVE-PROOF","category","MEDIUM_WHOLESALE"))).get("id").asLong();
  assertEquals(403,call("DELETE","/api/customers/"+customerId,worker,null).statusCode());
  assertEquals(204,call("DELETE","/api/customers/"+customerId,admin,null).statusCode());
  assertFalse(call("GET","/api/customers",admin,null).body().contains("ARCHIVE-PROOF"));
  assertTrue(call("GET","/api/customers/page?includeHidden=true",admin,null).body().contains("ARCHIVE-PROOF"));
  assertFalse(call("GET","/api/customers/page",worker,null).body().contains("ARCHIVE-PROOF"));
  assertEquals(403,call("GET","/api/customers/page?includeHidden=true",worker,null).statusCode());
  assertTrue(call("GET","/api/customers/hidden",admin,null).body().contains("ARCHIVE-PROOF"));
  assertEquals(403,call("GET","/api/customers/hidden",worker,null).statusCode());
  assertEquals(403,call("POST","/api/customers/"+customerId+"/restore",worker,null).statusCode());
  assertEquals(200,call("POST","/api/customers/"+customerId+"/restore",admin,null).statusCode());
  long warehouseId=body(call("POST","/api/warehouses",admin,Map.of("name","STOCK-PROOF"))).get("id").asLong();
  long productId=body(call("POST","/api/products",admin,Map.of("name","STOCK-PROOF-PRODUCT","purchasePrice",0,"wholesalePrice",0))).get("id").asLong();
  var add=call("POST","/api/warehouses/"+warehouseId+"/items",admin,Map.of("productId",productId,"quantity",3));
  assertEquals(201,add.statusCode(),add.body());
  assertEquals(409,call("POST","/api/warehouses/"+warehouseId+"/items",admin,Map.of("productId",productId,"quantity",2)).statusCode());
  assertEquals(400,call("POST","/api/warehouses/"+warehouseId+"/items",admin,Map.of("productId",productId,"quantity",-1)).statusCode());
  var newProduct=Map.of("name","ATOMIC-STOCK-PROOF","unit","قطعة","code","NEW-1","description","New product","purchasePrice",2,"wholesalePrice",3,"retailPrice",4,"quantity",5);
  var created=call("POST","/api/warehouses/"+warehouseId+"/products",admin,newProduct);
  assertEquals(201,created.statusCode(),created.body());
  assertEquals(5,body(created).get("quantity").asInt());
  assertEquals(409,call("POST","/api/warehouses/"+warehouseId+"/products",admin,newProduct).statusCode());
  assertEquals(400,call("POST","/api/warehouses/"+warehouseId+"/products",admin,Map.of("name","INVALID-STOCK-PROOF","purchasePrice",2,"wholesalePrice",3,"retailPrice",4,"quantity",-1)).statusCode());
  var zeroStock=call("POST","/api/warehouses/"+warehouseId+"/products",admin,Map.of("name","ZERO-STOCK-PROOF","purchasePrice",2,"wholesalePrice",3,"retailPrice",4,"quantity",0));
  assertEquals(201,zeroStock.statusCode(),zeroStock.body());
  assertEquals(0,body(zeroStock).get("quantity").asInt());
  long retailSupplierId=body(call("POST","/api/customers",admin,Map.of("name","RETAIL-SUPPLIER-PROOF","category","SMALL_WHOLESALE"))).get("id").asLong();
  var retailPurchase=call("POST","/api/invoices",admin,Map.of("invoiceNumber","PUR-RETAIL-PROOF","customerId",retailSupplierId,
    "type","SMALL_WHOLESALE","direction","PURCHASE","discount",0,"items",List.of(Map.of("productId",body(zeroStock).get("productId").asLong(),"warehouseId",warehouseId,"quantity",2,"discount",0))));
  assertEquals(201,retailPurchase.statusCode(),retailPurchase.body());
  assertEquals("CONFIRMED",body(retailPurchase).get("status").asText());
  long stockId=body(created).get("id").asLong();
  long createdProductId=body(created).get("productId").asLong();
  assertEquals("NEW-1",body(call("GET","/api/products/"+createdProductId,admin,null)).get("code").asText());
  long version=body(created).get("version").asLong();
  var edit=Map.of("name","ATOMIC-STOCK-EDITED","unit","كرتونة","code","ABC-1","description","Edited product",
    "purchasePrice",6,"wholesalePrice",7,"retailPrice",8,"quantity",9,"version",version);
  var updated=call("PUT","/api/warehouse-stocks/"+stockId+"/product",worker,edit);
  assertEquals(200,updated.statusCode(),updated.body());
  assertEquals(9,body(updated).get("quantity").asInt());
  assertEquals("ATOMIC-STOCK-EDITED",body(call("GET","/api/products/"+createdProductId,admin,null)).get("name").asText());
  var invoiceItem=Map.of("productId",createdProductId,"warehouseId",warehouseId,"quantity",2,"discount",0);
  var invoice=call("POST","/api/invoices",admin,Map.of("invoiceNumber","INV-EDIT-PROOF","customerId",customerId,
    "type","MEDIUM_WHOLESALE","direction","SALE","discount",0,"items",List.of(invoiceItem)));
  assertEquals(201,invoice.statusCode(),invoice.body());
  long invoiceId=body(invoice).get("id").asLong();
  var persistedInvoice=call("GET","/api/invoices/"+invoiceId,admin,null);
  assertTrue(body(persistedInvoice).get("items").size()>0,persistedInvoice.body());
  long itemId=body(persistedInvoice).get("items").get(0).get("id").asLong();
  var changedItem=Map.of("id",itemId,"productId",createdProductId,"warehouseId",warehouseId,"quantity",3,"discount",0);
  var invoiceEdit=call("PUT","/api/invoices/"+invoiceId,worker,Map.of("invoiceNumber","INV-EDIT-PROOF","customerId",customerId,
    "type","MEDIUM_WHOLESALE","direction","SALE","discount",0,"notes","Edited","items",List.of(changedItem)));
  assertEquals(200,invoiceEdit.statusCode(),invoiceEdit.body());
  assertEquals(3,body(call("GET","/api/invoices/"+invoiceId,admin,null)).get("items").get(0).get("quantity").asInt());
  assertEquals(200,call("POST","/api/invoices/"+invoiceId+"/confirm",admin,null).statusCode());
  var payment=new com.baba.entity.Transaction();
  payment.setCustomer(customers.findById(customerId).orElseThrow());
  payment.setType(com.baba.enums.TransactionType.INCOME);
  payment.setPaymentMethod(com.baba.enums.PaymentMethod.CASH);
  payment.setAmount(new java.math.BigDecimal("2.00"));
  payment.setCreatedAt(invoices.findById(invoiceId).orElseThrow().getCreatedAt().plusMinutes(1));
  transactionRows.saveAndFlush(payment);
  var ledger=body(call("GET","/api/customers/"+customerId+"/ledger",worker,null));
  assertEquals(2,ledger.size());
  assertEquals("INVOICE",ledger.get(0).get("kind").asText());
  assertEquals("TRANSACTION",ledger.get(1).get("kind").asText());
  assertEquals(-2,ledger.get(1).get("balance").decimalValue()
    .subtract(ledger.get(0).get("balance").decimalValue()).intValue());
  var stale=new HashMap<>(edit);stale.put("name","SHOULD-ROLL-BACK");
  assertEquals(400,call("PUT","/api/warehouse-stocks/"+stockId+"/product",worker,stale).statusCode());
  assertEquals("ATOMIC-STOCK-EDITED",body(call("GET","/api/products/"+createdProductId,admin,null)).get("name").asText());
 }
 @Test void backupRoutesRejectEmployeesAndAnonymousUsers()throws Exception{
  var admin=users.saveAndFlush(new User("Backup admin","backup-admin@example.test",passwords.encode("Admin123"),Role.ADMIN));
  var employee=users.saveAndFlush(new User("Backup employee","backup-employee@example.test",passwords.encode("Work1234"),Role.EMPLOYEE));
  assertEquals(401,call("GET","/api/admin/backups/pending",null,null).statusCode());
  assertEquals(403,call("GET","/api/admin/backups/pending",jwt.issue(employee),null).statusCode());
  assertNotEquals(403,call("GET","/api/admin/backups/pending",jwt.issue(admin),null).statusCode());
 }
 @Test void administratorCredentialChangesAreServerAuthorizedAndRevokeSessions()throws Exception{
  var admin=users.saveAndFlush(new User("Credential administrator","credentials-admin@example.test",passwords.encode("Admin123"),Role.ADMIN));
  var worker=users.saveAndFlush(new User("Credential worker","credentials-worker@example.test",passwords.encode("Work1234"),Role.EMPLOYEE));
  String administrator=jwt.issue(admin),employee=jwt.issue(worker);
  String path="/api/admin/users/"+worker.getId()+"/credentials";
  var valid=Map.of("email","credentials-renamed@example.test","newPassword","Reset123","currentPassword","Admin123");
  assertEquals(401,call("PUT",path,null,valid).statusCode());
  assertEquals(403,call("PUT",path,employee,valid).statusCode());
  assertEquals(400,call("PUT",path,administrator,Map.of("email","credentials-renamed@example.test","newPassword","Reset123","currentPassword","wrong-password")).statusCode());
  assertEquals(400,call("PUT",path,administrator,Map.of("email","credentials-renamed@example.test","newPassword","Reset123")).statusCode());
  for(String invalid:List.of("12345678","abcdefgh","Abcd123!","Abc1234","Abcd12345","عربي1234")){
   assertEquals(400,call("PUT",path,administrator,Map.of("email","credentials-renamed@example.test","newPassword",invalid,"currentPassword","Admin123")).statusCode());
   var code=createCode(administrator,"Invalid password");
   var request=new HashMap<>(registration("policy-"+code.get("details").get("id").asLong()+"@example.test",code.get("code").asText()));request.put("password",invalid);
   assertEquals(400,call("POST","/api/auth/register",null,request).statusCode());
   assertEquals(0,codes.findById(code.get("details").get("id").asLong()).orElseThrow().getUseCount());
  }
  assertEquals(409,call("PUT",path,administrator,Map.of("email",admin.getEmail(),"newPassword","Reset123","currentPassword","Admin123")).statusCode());
  assertEquals(200,call("GET","/api/auth/me",employee,null).statusCode());
  var changed=new HashMap<>(valid);changed.put("role","ADMIN");
  var response=call("PUT",path,administrator,changed);assertEquals(200,response.statusCode(),response.body());assertFalse(response.body().contains("password"));
  var persisted=users.findById(worker.getId()).orElseThrow();assertEquals(Role.EMPLOYEE,persisted.getRole());assertEquals("credentials-renamed@example.test",persisted.getEmail());
  assertTrue(passwords.matches("Reset123",persisted.getPasswordHash()));assertFalse(passwords.matches("Work1234",persisted.getPasswordHash()));
  assertEquals(401,call("GET","/api/auth/me",employee,null).statusCode());
  assertEquals(401,call("POST","/api/auth/login",null,Map.of("email","credentials-worker@example.test","password","Work1234")).statusCode());
  assertEquals(401,call("POST","/api/auth/login",null,Map.of("email",persisted.getEmail(),"password","Work1234")).statusCode());
  var logged=call("POST","/api/auth/login",null,Map.of("email",persisted.getEmail(),"password","Reset123"));assertEquals(200,logged.statusCode());
  String secondToken=body(logged).get("token").asText();
  assertEquals(200,call("PUT",path,administrator,Map.of("email","credentials-email-only@example.test","newPassword","","currentPassword","Admin123")).statusCode());
  assertEquals(401,call("GET","/api/auth/me",secondToken,null).statusCode());
  assertEquals(200,call("POST","/api/auth/login",null,Map.of("email","credentials-email-only@example.test","password","Reset123")).statusCode());
  var self=call("PUT","/api/admin/users/"+admin.getId()+"/credentials",administrator,Map.of("email","credentials-admin-new@example.test","newPassword","Neww1234","currentPassword","Admin123"));assertEquals(200,self.statusCode(),self.body());
  assertEquals(401,call("GET","/api/admin/users",administrator,null).statusCode());
  assertEquals(200,call("POST","/api/auth/login",null,Map.of("email","credentials-admin-new@example.test","password","Neww1234")).statusCode());
  var legacy=users.saveAndFlush(new User("Legacy worker","legacy-worker@example.test",passwords.encode("Existing-long-password-123!"),Role.EMPLOYEE));
  assertEquals(200,call("POST","/api/auth/login",null,Map.of("email",legacy.getEmail(),"password","Existing-long-password-123!")).statusCode());
 }
 @Test void privateCustomerAndLinkedRecordsAreInvisibleToEmployees()throws Exception{
  var administrator=users.saveAndFlush(new User("Privacy admin","privacy-admin@example.test",passwords.encode("Admin123"),Role.ADMIN));
  var employee=users.saveAndFlush(new User("Privacy worker","privacy-worker@example.test",passwords.encode("Work1234"),Role.EMPLOYEE));
  String admin=jwt.issue(administrator),worker=jwt.issue(employee);
  var privateRequest=Map.of("name","PRIVATE-PROOF","category","MEDIUM_WHOLESALE","adminOnly",true);
  assertEquals(403,call("POST","/api/customers",worker,privateRequest).statusCode());
  var created=call("POST","/api/customers",admin,privateRequest);assertEquals(201,created.statusCode(),created.body());long privateId=body(created).get("id").asLong();
  var publicResponse=call("POST","/api/customers",admin,Map.of("name","PUBLIC-PROOF","category","MEDIUM_WHOLESALE"));assertEquals(201,publicResponse.statusCode());long publicId=body(publicResponse).get("id").asLong();
  assertEquals(200,call("GET","/api/customers/"+privateId,admin,null).statusCode());
  assertEquals(404,call("GET","/api/customers/"+privateId,worker,null).statusCode());
  var employeeList=call("GET","/api/customers",worker,null);assertEquals(200,employeeList.statusCode());assertFalse(employeeList.body().contains("PRIVATE-PROOF"));assertTrue(employeeList.body().contains("PUBLIC-PROOF"));
  var page=call("GET","/api/customers/page?keyword=PRIVATE-PROOF",worker,null);assertEquals(200,page.statusCode());assertEquals(0,body(page).get("totalElements").asLong());
  assertEquals(403,call("PUT","/api/customers/"+publicId,worker,Map.of("name","PUBLIC-PROOF","category","MEDIUM_WHOLESALE","adminOnly",true)).statusCode());
  assertEquals(404,call("PUT","/api/customers/"+privateId,worker,Map.of("name","PRIVATE-PROOF","category","MEDIUM_WHOLESALE","adminOnly",false)).statusCode());
  long[] ids;
  var context=org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
  context.setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(administrator.getEmail(),null,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))));
  org.springframework.security.core.context.SecurityContextHolder.setContext(context);
  try{
   ids=privacyTransaction.execute(status->{
    var hidden=privacyEntities.find(com.baba.entity.Customer.class,privateId);var visible=privacyEntities.find(com.baba.entity.Customer.class,publicId);
    var product=new com.baba.entity.Product();product.setName("Privacy product");privacyEntities.persist(product);
    var warehouse=new com.baba.entity.Warehouse();warehouse.setName("Privacy warehouse");privacyEntities.persist(warehouse);
    var invoice=new com.baba.entity.Invoice();invoice.setCustomer(hidden);invoice.setInvoiceNumber("INV-PRIVATE-PROOF");invoice.setType(com.baba.enums.InvoiceType.MEDIUM_WHOLESALE);invoice.setStatus(com.baba.enums.InvoiceStatus.CONFIRMED);invoice.setTotal(new java.math.BigDecimal("50"));privacyEntities.persist(invoice);
    var item=new com.baba.entity.InvoiceItem();item.setInvoice(invoice);item.setProduct(product);item.setProductName(product.getName());item.setQuantity(BigDecimal.valueOf(1));item.setUnitPrice(new java.math.BigDecimal("50"));item.setLineTotal(new java.math.BigDecimal("50"));privacyEntities.persist(item);
    var transaction=new com.baba.entity.Transaction();transaction.setCustomer(hidden);transaction.setInvoice(invoice);transaction.setType(com.baba.enums.TransactionType.INCOME);transaction.setPaymentMethod(com.baba.enums.PaymentMethod.BANK_TRANSFER);transaction.setAmount(new java.math.BigDecimal("10"));transaction.setNotes("PRIVATE-PROOF");privacyEntities.persist(transaction);
    var indirect=new com.baba.entity.Transaction();indirect.setCustomer(visible);indirect.setInvoice(invoice);indirect.setType(com.baba.enums.TransactionType.INCOME);indirect.setPaymentMethod(com.baba.enums.PaymentMethod.BANK_TRANSFER);indirect.setAmount(new java.math.BigDecimal("5"));indirect.setNotes("PRIVATE-PROOF-INDIRECT");privacyEntities.persist(indirect);
    var receipt=new com.baba.entity.Receipt();receipt.setCustomer(hidden);receipt.setInvoice(invoice);receipt.setReceiptNumber("RC-PRIVATE-PROOF");receipt.setAmount(new java.math.BigDecimal("10"));receipt.setPaymentMethod(com.baba.enums.PaymentMethod.BANK_TRANSFER);privacyEntities.persist(receipt);
    var price=new com.baba.entity.CustomerPrice();price.setCustomer(hidden);price.setProduct(product);price.setPrice(new java.math.BigDecimal("9"));privacyEntities.persist(price);
    var movement=new com.baba.entity.InventoryMovement();movement.setProduct(product);movement.setWarehouse(warehouse);movement.setInvoiceItem(item);movement.setType(com.baba.enums.MovementType.OUT);movement.setQuantity(BigDecimal.valueOf(1));movement.setNotes("PRIVATE-PROOF");privacyEntities.persist(movement);
    var waste=new com.baba.entity.StockReturnWaste();waste.setOperationNumber("W-PRIVATE-PROOF");waste.setType(com.baba.enums.StockOperationType.WASTE);waste.setProduct(product);waste.setWarehouse(warehouse);waste.setCustomer(hidden);waste.setCustomerDisplayName("PRIVATE-PROOF");waste.setQuantity(BigDecimal.valueOf(1));waste.setOperationDate(java.time.LocalDate.now());waste.setNotes("PRIVATE-PROOF");privacyEntities.persist(waste);
    privacyEntities.flush();return new long[]{invoice.getId(),item.getId(),transaction.getId(),receipt.getId(),price.getId(),movement.getId(),waste.getId(),product.getId(),warehouse.getId()};
   });
  }finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
  assertEquals(404,call("GET","/api/invoices/"+ids[0],worker,null).statusCode());
  assertEquals(404,call("GET","/api/transactions/"+ids[2]+"/receipt",worker,null).statusCode());
  assertEquals(404,call("DELETE","/api/invoices/"+ids[0],worker,null).statusCode());
  assertEquals(404,call("DELETE","/api/customer-prices/"+ids[4],worker,null).statusCode());
  assertEquals(403,call("GET","/api/inventory-movements",worker,null).statusCode());
  assertEquals(200,call("GET","/api/inventory-movements",admin,null).statusCode());
  var publicLedger=call("GET","/api/customers/"+publicId+"/ledger/page",worker,null);
  assertEquals(200,publicLedger.statusCode());assertEquals(0,body(publicLedger).get("totalElements").asLong());
  assertEquals(404,call("GET","/api/customers/"+privateId+"/ledger/page",worker,null).statusCode());
  assertEquals(1,body(call("GET","/api/customers/"+publicId+"/ledger/page",admin,null)).get("totalElements").asLong());
  for(String path:List.of("/api/invoices","/api/invoices/page","/api/transactions","/api/transactions/page","/api/receipts","/api/customer-prices","/api/returns-waste","/api/customers/"+publicId+"/transactions")){
   var response=call("GET",path,worker,null);assertEquals(200,response.statusCode(),path+" "+response.body());assertFalse(response.body().contains("PRIVATE-PROOF"),path);
  }
  var invoicePage=call("GET","/api/invoices/page?keyword=PRIVATE-PROOF",worker,null);assertEquals(0,body(invoicePage).get("totalElements").asLong());
  var payment=call("GET","/api/invoices/payment-summary",worker,null);assertEquals(200,payment.statusCode());assertFalse(body(payment).has(String.valueOf(ids[0])));
  assertEquals(404,call("GET","/api/customers/"+privateId+"/invoices/summary",worker,null).statusCode());
  assertEquals(404,call("GET","/api/customers/"+privateId+"/transactions",worker,null).statusCode());
  assertEquals(403,call("DELETE","/api/customers/"+privateId,worker,null).statusCode());
  var directPrice=call("GET","/api/customer-prices/customer/"+privateId,worker,null);assertTrue(directPrice.statusCode()==404||directPrice.statusCode()==200&&!directPrice.body().contains("PRIVATE-PROOF"));
  assertEquals(200,call("GET","/api/invoices/"+ids[0],admin,null).statusCode());
  assertTrue(call("GET","/api/invoices",admin,null).body().contains("PRIVATE-PROOF"));
  var unhide=call("PUT","/api/customers/"+privateId,admin,Map.of("name","PRIVATE-PROOF","category","MEDIUM_WHOLESALE","adminOnly",false));assertEquals(200,unhide.statusCode(),unhide.body());
  assertEquals(200,call("GET","/api/customers/"+privateId,worker,null).statusCode());
  assertEquals(200,call("GET","/api/invoices/"+ids[0],worker,null).statusCode());
  assertTrue(call("GET","/api/transactions",worker,null).body().contains("PRIVATE-PROOF"));
 }
 @Test void fullRegistrationAuthorizationDeletionAndConcurrencyFlow()throws Exception{
  var admin=users.findByEmail("admin@example.test").orElseThrow();String adminToken=jwt.issue(admin);
  assertEquals(401,call("GET","/api/customers",null,null).statusCode());
  assertEquals(401,call("GET","/api/transactions/123/receipt",null,null).statusCode());
  assertEquals(401,call("GET","/api/admin/users","broken.token.value",null).statusCode());
  var preflight=HttpRequest.newBuilder(URI.create("http://localhost:"+env.getProperty("local.server.port")+"/api/admin/users"))
   .header("Origin","http://localhost:5173").header("Access-Control-Request-Method","GET").method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build();
  assertEquals(200,http.send(preflight,HttpResponse.BodyHandlers.ofString()).statusCode());
  var invitation=createCode(adminToken,"Single use");String raw=invitation.get("code").asText();long codeId=invitation.get("details").get("id").asLong();
  var stored=codes.findById(codeId).orElseThrow();assertEquals(0,stored.getUseCount());
  assertEquals(400,call("POST","/api/auth/register",null,registration("bad@example.test","wrong-code")).statusCode());
  var req=new HashMap<>(registration("worker@example.test",raw));req.put("role","ADMIN");
  var registered=call("POST","/api/auth/register",null,req);assertEquals(201,registered.statusCode(),registered.body());
  var session=body(registered);assertEquals("EMPLOYEE",session.get("user").get("role").asText());
  String employee=session.get("token").asText();long userId=session.get("user").get("id").asLong();
  assertNotEquals("Work1234",users.findById(userId).orElseThrow().getPasswordHash());
  assertEquals(1,codes.findById(codeId).orElseThrow().getUseCount());
  assertEquals(400,call("POST","/api/auth/register",null,registration("reuse@example.test",raw)).statusCode());
  assertFalse(users.existsByEmail("reuse@example.test"));
  assertEquals(403,call("GET","/api/admin/users",employee,null).statusCode());
  assertEquals(403,call("POST","/api/admin/registration-codes",employee,Map.of("label","forbidden")).statusCode());
  assertEquals(403,call("DELETE","/api/admin/registration-codes/"+codeId,employee,null).statusCode());
  assertEquals(403,call("DELETE","/api/admin/users/"+admin.getId(),employee,null).statusCode());
  assertEquals(403,call("GET","/actuator/prometheus",employee,null).statusCode());
  assertEquals(403,call("GET","/api/dashboard/summary",employee,null).statusCode());
  assertEquals(200,call("GET","/api/dashboard/summary",adminToken,null).statusCode());
  assertEquals(200,call("GET","/api/customers",employee,null).statusCode());
  assertEquals(201,call("POST","/api/products",employee,Map.of("name","Allowed worker product","code","TEST-PRODUCT","unit","piece","purchasePrice",0,"wholesalePrice",0)).statusCode());
  var list=call("GET","/api/admin/users",adminToken,null);assertEquals(200,list.statusCode());assertFalse(list.body().contains("passwordHash"));
  var listing=call("GET","/api/admin/registration-codes",adminToken,null);assertFalse(listing.body().contains(raw));assertFalse(listing.body().contains(RegistrationCodeService.hash(raw)));
  var revoked=createCode(adminToken,"Revoked");long revokedId=revoked.get("details").get("id").asLong();
  assertEquals(204,call("DELETE","/api/admin/registration-codes/"+revokedId,adminToken,null).statusCode());
  assertEquals(400,call("POST","/api/auth/register",null,registration("revoked@example.test",revoked.get("code").asText())).statusCode());
  var rollback=createCode(adminToken,"Rollback");String rollbackRaw=rollback.get("code").asText();
  assertEquals(409,call("POST","/api/auth/register",null,registration("worker@example.test",rollbackRaw)).statusCode());
  assertEquals(201,call("POST","/api/auth/register",null,registration("second@example.test",rollbackRaw)).statusCode());
  var race=createCode(adminToken,"Concurrent");String raceCode=race.get("code").asText();
  var executor=Executors.newFixedThreadPool(2);
  try {
   var gate=new CountDownLatch(1);
   var a=executor.submit(()->{gate.await();return call("POST","/api/auth/register",null,registration("race-a@example.test",raceCode)).statusCode();});
   var b=executor.submit(()->{gate.await();return call("POST","/api/auth/register",null,registration("race-b@example.test",raceCode)).statusCode();});gate.countDown();
   var statuses=new ArrayList<>(List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)));Collections.sort(statuses);assertEquals(List.of(201,400),statuses);
  } finally {
   executor.shutdownNow();
  }
  assertEquals(401,call("POST","/api/auth/login",null,Map.of("email","worker@example.test","password","incorrect-password")).statusCode());
  assertEquals(200,call("POST","/api/auth/login",null,Map.of("email","worker@example.test","password","Work1234")).statusCode());
  assertEquals(400,call("DELETE","/api/admin/users/"+admin.getId(),adminToken,null).statusCode());
  assertEquals(204,call("DELETE","/api/admin/users/"+userId,adminToken,null).statusCode());assertFalse(users.existsById(userId));
  assertEquals(401,call("GET","/api/customers",employee,null).statusCode());
  assertEquals(401,call("POST","/api/auth/login",null,Map.of("email","worker@example.test","password","Work1234")).statusCode());
  assertEquals(400,call("POST","/api/auth/register",null,registration("deleted-reuse@example.test",raw)).statusCode());
  var second=users.findByEmail("second@example.test").orElseThrow();String secondToken=jwt.issue(second);
  assertEquals(204,call("POST","/api/auth/logout",secondToken,null).statusCode());
  assertEquals(401,call("GET","/api/customers",secondToken,null).statusCode());
  var otherAdmin=users.saveAndFlush(new User("Other admin","other-admin@example.test",passwords.encode("Admin456"),Role.ADMIN));
  String otherToken=jwt.issue(otherAdmin);createCode(otherToken,"Created by deleted admin");
  assertEquals(204,call("DELETE","/api/admin/users/"+otherAdmin.getId(),adminToken,null).statusCode());assertFalse(users.existsById(otherAdmin.getId()));
  assertEquals(401,call("GET","/api/admin/users",otherToken,null).statusCode());
 }
}
