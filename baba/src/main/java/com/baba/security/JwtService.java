package com.baba.security;
import com.baba.entity.User;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
@Service
public class JwtService {
 private final JwtEncoder encoder; private final JwtDecoder decoder; private final long ttl;
 public JwtService(@Value("${app.security.jwt-secret}") String secret,@Value("${app.security.jwt-ttl-seconds:604800}") long ttl){
  byte[] bytes;
  try{bytes=Base64.getDecoder().decode(secret);}catch(IllegalArgumentException e){throw new IllegalStateException("JWT_SECRET must be Base64",e);}
  if(bytes.length<32)throw new IllegalStateException("JWT_SECRET must contain at least 32 random bytes");
  if(ttl<60||ttl>604800)throw new IllegalStateException("JWT lifetime must be 60..604800 seconds");
  var key=new SecretKeySpec(bytes,"HmacSHA256");this.ttl=ttl;
  encoder=new NimbusJwtEncoder(new ImmutableSecret<>(key));
  var nimbus=NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
  nimbus.setJwtValidator(new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(java.time.Duration.ZERO), new JwtIssuerValidator("baba")));decoder=nimbus;
 }
 public long ttlSeconds(){return ttl;}
 public String issue(User user){
  Instant now=Instant.now();
  var claims=JwtClaimsSet.builder().issuer("baba").subject(user.getId().toString()).issuedAt(now).expiresAt(now.plusSeconds(ttl))
   .id(UUID.randomUUID().toString()).claim("version",user.getTokenVersion()).build();
  return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
 }
 public Jwt verify(String token){return decoder.decode(token);}
}
