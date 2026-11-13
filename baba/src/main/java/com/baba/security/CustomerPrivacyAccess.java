package com.baba.security;
import java.util.function.Supplier;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
@Component
public class CustomerPrivacyAccess implements Supplier<Boolean> {
 public static boolean isAdmin(){var auth=SecurityContextHolder.getContext().getAuthentication();return auth!=null&&auth.isAuthenticated()&&auth.getAuthorities().stream().anyMatch(a->"ROLE_ADMIN".equals(a.getAuthority()));}
 @Override public Boolean get(){return isAdmin();}
}
