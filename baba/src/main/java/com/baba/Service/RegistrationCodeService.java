package com.baba.Service;
import com.baba.entity.*;
import com.baba.repository.*;
import com.baba.exception.BusinessRuleException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.time.Instant;
@Service
public class RegistrationCodeService {
 public record CodeView(Long id,String label,Instant createdAt,Instant revokedAt,long useCount,boolean active){
  static CodeView from(RegistrationCode c){return new CodeView(c.getId(),c.getLabel(),c.getCreatedAt(),c.getRevokedAt(),c.getUseCount(),c.isActive());}
 }
 public record CreatedCode(String code,CodeView details){}
 private final RegistrationCodeRepository codes;private final UserRepository users;
 public RegistrationCodeService(RegistrationCodeRepository codes,UserRepository users){this.codes=codes;this.users=users;}
 public static String hash(String code){
  try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.trim().getBytes(StandardCharsets.UTF_8)));}
  catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
 }
 @Transactional public CreatedCode create(String label,String adminEmail){
  byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);
  String raw=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  var creator=users.findByEmail(adminEmail).orElseThrow();
  var saved=codes.save(new RegistrationCode(hash(raw),label==null?"":label.trim(),creator));
  return new CreatedCode(raw,CodeView.from(saved));
 }
 @Transactional(readOnly=true) public com.baba.dto.PagedResponse<CodeView> page(String keyword,int page,int size){
  int safePage=Math.max(0,page);int safeSize=Math.max(1,Math.min(size,100));
  return com.baba.dto.PagedResponse.from(codes.searchPage(keyword==null?"":keyword.trim(),
   org.springframework.data.domain.PageRequest.of(safePage,safeSize)).map(CodeView::from));
 }
 @Transactional(readOnly=true) public List<CodeView> list(){return codes.findAllByOrderByCreatedAtDesc().stream().map(CodeView::from).toList();}
 @Transactional public void revoke(Long id){codes.lockById(id).orElseThrow(()->new BusinessRuleException("الكود غير موجود.")).revoke();}
 // Must run inside the same transaction as user creation; also serializes revocation.
 public RegistrationCode requireActive(String raw){
  var code=codes.lockByHash(hash(raw)).orElseThrow(()->new BusinessRuleException("كود التسجيل غير صالح أو تم إلغاؤه."));
  if(!code.isActive() || code.getUseCount()>0)throw new BusinessRuleException("كود التسجيل غير صالح أو تم إلغاؤه.");
  return code;
 }
}
