package com.baba.Service;
import com.baba.dto.AuthDTO.UserView;
import com.baba.repository.*;
import com.baba.enums.Role;
import com.baba.exception.BusinessRuleException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
@Service
public class UserManagementService {
 private final UserRepository users;private final RegistrationCodeRepository codes;
 private final org.springframework.security.crypto.password.PasswordEncoder passwords;
 public UserManagementService(UserRepository users,RegistrationCodeRepository codes,org.springframework.security.crypto.password.PasswordEncoder passwords){this.users=users;this.codes=codes;this.passwords=passwords;}
 @Transactional(readOnly=true) public com.baba.dto.PagedResponse<UserView> page(String keyword,int page,int size){
  int safePage=Math.max(0,page);int safeSize=Math.max(1,Math.min(size,100));
  return com.baba.dto.PagedResponse.from(users.searchPage(keyword==null?"":keyword.trim(),
   org.springframework.data.domain.PageRequest.of(safePage,safeSize)).map(UserView::from));
 }
 @Transactional(readOnly=true) public List<UserView> list(){return users.findAll().stream().map(UserView::from).toList();}
 @Transactional @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
 public UserView updateCredentials(Long id,com.baba.dto.AuthDTO.UpdateCredentialsRequest request,String actor){
  users.lockAdministrators();
  var administrator=users.findByEmail(actor).orElseThrow(()->new org.springframework.security.authentication.BadCredentialsException("يرجى تسجيل الدخول."));
  if(administrator.getRole()!=Role.ADMIN || !administrator.isEnabled())throw new org.springframework.security.access.AccessDeniedException("غير مسموح.");
  if(!passwords.matches(request.currentPassword(),administrator.getPasswordHash()))throw new BusinessRuleException("كلمة مرور الأدمن الحالية غير صحيحة.");
  var target=users.lockById(id).orElseThrow(()->new BusinessRuleException("المستخدم غير موجود."));
  String email=request.email().trim().toLowerCase(java.util.Locale.ROOT);
  var existing=users.findByEmail(email);
  if(existing.isPresent()&&!existing.get().getId().equals(id))throw new com.baba.exception.DuplicateResourceException("Email already exists");
  String newPassword=request.newPassword();
  if(newPassword!=null&&!newPassword.isEmpty())com.baba.security.PasswordPolicy.validate(newPassword);
  boolean passwordChanged=newPassword!=null&&!newPassword.isEmpty();
  if(!passwordChanged&&email.equals(target.getEmail()))throw new BusinessRuleException("لم يتم تغيير بيانات الحساب.");
  target.updateCredentials(email,passwordChanged?passwords.encode(newPassword):null);
  users.flush();
  return UserView.from(target);
 }
 @Transactional public void delete(Long id,String actor){
  // Serialize administrative deletions, so the final administrator cannot disappear.
  var admins=users.lockAdministrators();
  var target=users.findById(id).orElseThrow(()->new BusinessRuleException("المستخدم غير موجود."));
  if(target.getEmail().equals(actor))throw new BusinessRuleException("لا يمكنك حذف الحساب الذي تستخدمه حاليًا.");
  if(target.getRole()==Role.ADMIN && admins.size()<=1)throw new BusinessRuleException("لا يمكن حذف آخر أدمن.");
  codes.detachCreator(id);users.delete(target);users.flush();
 }
}
