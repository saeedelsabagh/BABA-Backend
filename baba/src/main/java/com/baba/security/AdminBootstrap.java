package com.baba.security;
import com.baba.entity.User;
import com.baba.enums.Role;
import com.baba.repository.UserRepository;
import com.baba.Service.AuthService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;
@Component
public class AdminBootstrap implements ApplicationRunner {
 private final UserRepository users;private final PasswordEncoder passwords;private final String email,password;
 public AdminBootstrap(UserRepository users,PasswordEncoder passwords,@Value("${app.security.bootstrap-admin-email:}") String email,@Value("${app.security.bootstrap-admin-password:}") String password){this.users=users;this.passwords=passwords;this.email=email;this.password=password;}
 @Override @Transactional public void run(ApplicationArguments args){
  if(users.existsByRole(Role.ADMIN))return;
  if(email.isBlank()||password.isBlank())throw new IllegalStateException("First startup requires BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD");
  if(!email.matches("^[^ @]+@[^ @]+[.][^ @]+$")||email.length()>254)throw new IllegalStateException("Invalid bootstrap administrator settings");
  PasswordPolicy.validate(password);
  String normalized=email.trim().toLowerCase(Locale.ROOT);
  if(users.existsByEmail(normalized))throw new IllegalStateException("Bootstrap email already belongs to a user; no automatic promotion is permitted");
  users.saveAndFlush(new User("Administrator",normalized,passwords.encode(password),Role.ADMIN));
 }
}
