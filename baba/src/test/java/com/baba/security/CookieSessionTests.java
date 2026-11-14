package com.baba.security;
import com.baba.entity.User;
import com.baba.enums.Role;
import com.baba.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class CookieSessionTests {
 @Autowired Environment env;@Autowired UserRepository users;@Autowired PasswordEncoder passwords;@Autowired JwtService jwt;
 private final JsonMapper json=JsonMapper.builder().build();
 private URI uri(String path){return URI.create("http://localhost:"+env.getProperty("local.server.port")+path);}
 private HttpResponse<String> request(HttpClient browser,String method,String path,Object body,String csrf)throws Exception{
  var builder=HttpRequest.newBuilder(uri(path)).header("X-BABA-Session","cookie");
  if(csrf!=null)builder.header("X-CSRF-TOKEN",csrf);
  if(body!=null)builder.header("Content-Type","application/json");
  builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
  return browser.send(builder.build(),HttpResponse.BodyHandlers.ofString());
 }
 private String csrf(HttpClient browser)throws Exception{return json.readTree(request(browser,"GET","/api/auth/csrf",null,null).body()).get("token").asText();}
 @Test void browserSessionSurvivesReloadForOneWeekAndLogoutReallyRevokesIt()throws Exception{
  var user=users.saveAndFlush(new User("Cookie administrator","cookie-admin@example.test",passwords.encode("Admin123"),Role.ADMIN));
  CookieManager jar=new CookieManager(null,CookiePolicy.ACCEPT_ALL);var browser=HttpClient.newBuilder().cookieHandler(jar).build();
  assertEquals(204,request(browser,"GET","/api/auth/session",null,null).statusCode());
  var credentials=Map.of("email",user.getEmail(),"password","Admin123");
  var deniedLogin=request(browser,"POST","/api/auth/login",credentials,null); assertEquals(403,deniedLogin.statusCode()); assertEquals("CSRF_INVALID",json.readTree(deniedLogin.body()).get("code").asText());
  var login=request(browser,"POST","/api/auth/login",credentials,csrf(browser));assertEquals(200,login.statusCode(),login.body());
  var view=json.readTree(login.body());assertFalse(view.has("token"));assertEquals(user.getId(),view.get("user").get("id").asLong());
  String expiry=view.get("expiresAt").asText();
  long remaining=Duration.between(Instant.now(),Instant.parse(expiry)).getSeconds();assertTrue(remaining>604790 && remaining<=604800);
  var cookie=jar.getCookieStore().getCookies().stream().filter(c->c.getName().equals(SessionCookie.NAME)).findFirst().orElseThrow();
  assertTrue(cookie.isHttpOnly());assertEquals("/api",cookie.getPath());assertTrue(cookie.getMaxAge()>=604799);
  assertTrue(login.headers().allValues("Set-Cookie").stream().anyMatch(v->v.contains("SameSite=Lax")&&v.contains("Max-Age=604800")));
  var decoded=jwt.verify(cookie.getValue());assertEquals(604800,Duration.between(decoded.getIssuedAt(),decoded.getExpiresAt()).getSeconds());
  // New client instance with the same browser cookie jar simulates a page reload/reopen.
  var reloaded=HttpClient.newBuilder().cookieHandler(jar).build();
  var restored=request(reloaded,"GET","/api/auth/session",null,null);assertEquals(200,restored.statusCode());assertEquals(expiry,json.readTree(restored.body()).get("expiresAt").asText());
  assertEquals(200,request(reloaded,"GET","/api/admin/users",null,null).statusCode());
  assertEquals(403,request(reloaded,"POST","/api/auth/logout",null,null).statusCode());
  String originalToken=cookie.getValue();
  assertEquals(204,request(reloaded,"POST","/api/auth/logout",null,csrf(reloaded)).statusCode());
  assertEquals(204,request(reloaded,"GET","/api/auth/session",null,null).statusCode());
  var replay=HttpRequest.newBuilder(uri("/api/auth/session")).header("Cookie",SessionCookie.NAME+"="+originalToken).GET().build();
  assertEquals(204,HttpClient.newHttpClient().send(replay,HttpResponse.BodyHandlers.ofString()).statusCode());
  assertEquals(200,request(reloaded,"POST","/api/auth/login",credentials,csrf(reloaded)).statusCode());
  var change=Map.of("email","cookie-admin-new@example.test","newPassword","Neww1234","currentPassword","Admin123");
  assertEquals(200,request(reloaded,"PUT","/api/admin/users/"+user.getId()+"/credentials",change,csrf(reloaded)).statusCode());
  assertEquals(204,request(reloaded,"GET","/api/auth/session",null,null).statusCode());
  assertEquals(200,request(reloaded,"POST","/api/auth/login",Map.of("email","cookie-admin-new@example.test","password","Neww1234"),csrf(reloaded)).statusCode());
  users.deleteById(user.getId());
  assertEquals(204,request(reloaded,"GET","/api/auth/session",null,null).statusCode());
  assertEquals(401,request(reloaded,"GET","/api/customers",null,null).statusCode());
 }
}
