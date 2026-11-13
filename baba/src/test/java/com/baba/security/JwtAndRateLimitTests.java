package com.baba.security;
import com.baba.entity.User;
import com.baba.enums.Role;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.time.Instant;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
class JwtAndRateLimitTests {
 private final String secret="AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
 @Test void rejectsWeakSecret(){assertThrows(IllegalStateException.class,()->new JwtService("dGVzdA==",1800));}
 @Test void rejectsExpiredAndWrongSignatureTokens()throws Exception{
  var service=new JwtService(secret,1800);
  var claims=new com.nimbusds.jwt.JWTClaimsSet.Builder().issuer("baba").subject("1").expirationTime(java.util.Date.from(Instant.now().minusSeconds(300))).build();
  var signed=new com.nimbusds.jwt.SignedJWT(new com.nimbusds.jose.JWSHeader(com.nimbusds.jose.JWSAlgorithm.HS256),claims);
  signed.sign(new com.nimbusds.jose.crypto.MACSigner(Base64.getDecoder().decode(secret)));
  assertThrows(org.springframework.security.oauth2.jwt.JwtException.class,()->service.verify(signed.serialize()));
  var validClaims=new com.nimbusds.jwt.JWTClaimsSet.Builder().issuer("baba").subject("1").expirationTime(java.util.Date.from(Instant.now().plusSeconds(300))).build();
  var wrong=new com.nimbusds.jwt.SignedJWT(new com.nimbusds.jose.JWSHeader(com.nimbusds.jose.JWSAlgorithm.HS256),validClaims);
  byte[] otherKey=new byte[32];java.util.Arrays.fill(otherKey,(byte)1);wrong.sign(new com.nimbusds.jose.crypto.MACSigner(otherKey));
  assertThrows(org.springframework.security.oauth2.jwt.JwtException.class,()->service.verify(wrong.serialize()));
 }
 @Test void limitsAuthAttemptsAndIgnoresSpoofedForwardedHeader()throws Exception{
  var filter=new AuthRateLimitFilter(10);
  for(int i=0;i<11;i++){
   var request=new MockHttpServletRequest("POST","/api/auth/login");request.setServletPath("/api/auth/login");request.setRemoteAddr("10.0.0.1");request.addHeader("X-Forwarded-For","10.0.1."+i);
   var response=new MockHttpServletResponse();filter.doFilter(request,response,new MockFilterChain());
   assertEquals(i<10?200:429,response.getStatus());
  }
  var request=new MockHttpServletRequest("GET","/api/customers");request.setServletPath("/api/customers");request.setRemoteAddr("10.0.0.1");
  var response=new MockHttpServletResponse();filter.doFilter(request,response,new MockFilterChain());assertEquals(200,response.getStatus());
 }
}
