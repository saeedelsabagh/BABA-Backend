package com.baba.Service;
import com.baba.dto.AuthDTO.*;
import com.baba.entity.User;
import com.baba.enums.Role;
import com.baba.repository.UserRepository;
import com.baba.security.JwtService;
import com.baba.exception.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
@Service
public class AuthService {
 private final UserRepository users;private final RegistrationCodeService codes;private final PasswordEncoder passwords;private final JwtService jwt;
 private final String dummyHash;
 public AuthService(UserRepository users,RegistrationCodeService codes,PasswordEncoder passwords,JwtService jwt){this.users=users;this.codes=codes;this.passwords=passwords;this.jwt=jwt;dummyHash=passwords.encode("dummy-comparison-password");}
 public static void validatePassword(String password){if(password.getBytes(StandardCharsets.UTF_8).length>72)throw new BusinessRuleException("كلمة المرور طويلة جدًا؛ الحد الأقصى 72 بايت.");}
 @Transactional public AuthResponse register(RegisterRequest req){
  com.baba.security.PasswordPolicy.validate(req.password());String email=normalize(req.email());
  var code=codes.requireActive(req.code());
  if(users.existsByEmail(email))throw new DuplicateResourceException("Email already exists");
  var user=users.saveAndFlush(new User(req.name()==null?"":req.name().trim(),email,passwords.encode(req.password()),Role.EMPLOYEE));
  code.recordUse();return response(user);
 }
 @Transactional(readOnly=true) public AuthResponse login(LoginRequest req){
  validatePassword(req.password());var user=users.findByEmail(normalize(req.email()));
  boolean matches=passwords.matches(req.password(),user.map(User::getPasswordHash).orElse(dummyHash));
  if(!matches||user.isEmpty()||!user.get().isEnabled())throw new BadCredentialsException("بيانات الدخول غير صحيحة.");
  return response(user.get());
 }
 @Transactional public void logout(String email){users.revokeTokens(users.findByEmail(email).orElseThrow().getId());}
 @Transactional(readOnly=true) public UserView me(String email){return UserView.from(users.findByEmail(email).orElseThrow());}
 private AuthResponse response(User u){return new AuthResponse(jwt.issue(u),"Bearer",jwt.ttlSeconds(),UserView.from(u));}
 private String normalize(String email){return email.trim().toLowerCase(Locale.ROOT);}
}
