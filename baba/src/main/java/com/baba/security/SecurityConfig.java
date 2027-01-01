package com.baba.security;
import com.baba.idempotency.IdempotencyFilter;
import com.baba.idempotency.IdempotencyProperties;
import com.baba.idempotency.IdempotencyStore;
import com.baba.repository.UserRepository;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
@Configuration @EnableMethodSecurity
public class SecurityConfig {
 @Bean PasswordEncoder passwordEncoder(){return new BCryptPasswordEncoder(12);}
 @Bean SecurityFilterChain securityFilterChain(HttpSecurity http,JwtService jwt,UserRepository users,SecurityExceptionHandler errors,SessionCookie cookies,IdempotencyStore idempotencyStore,IdempotencyProperties idempotencyProperties,@org.springframework.beans.factory.annotation.Value("${app.security.auth-attempts-per-minute:10}") int attempts,@org.springframework.beans.factory.annotation.Value("${app.security.cookie-secure:false}") boolean secureCookie)throws Exception{
  var csrfRepository=new org.springframework.security.web.csrf.CookieCsrfTokenRepository();
  csrfRepository.setCookieName("BABA_CSRF");csrfRepository.setCookiePath("/api");csrfRepository.setHeaderName("X-CSRF-TOKEN");
  csrfRepository.setCookieCustomizer(cookie -> cookie.secure(secureCookie));
  http.csrf(c->c.csrfTokenRepository(csrfRepository)
    .csrfTokenRequestHandler(new org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler())
    .ignoringRequestMatchers(req->req.getHeader("Authorization")!=null && req.getHeader("Authorization").startsWith("Bearer ") && SessionCookie.read(req)==null))
   .cors(c->{})
   .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
   .formLogin(f->f.disable()).httpBasic(b->b.disable()).logout(l->l.disable())
   .exceptionHandling(e->e.authenticationEntryPoint(errors).accessDeniedHandler(errors))
   .authorizeHttpRequests(a->a
    .requestMatchers(HttpMethod.POST,"/api/auth/register","/api/auth/login").permitAll()
    .requestMatchers(HttpMethod.GET,"/actuator/health","/api/auth/csrf","/api/auth/session").permitAll()
    .requestMatchers("/api/admin/**","/api/dashboard/**","/actuator/**").hasRole("ADMIN")
    .requestMatchers("/api/auth/me","/api/auth/logout").authenticated()
    .requestMatchers("/api/**").hasAnyRole("ADMIN","EMPLOYEE")
    .anyRequest().hasRole("ADMIN"))
   .addFilterBefore(new JwtFilter(jwt,users,cookies),UsernamePasswordAuthenticationFilter.class)
   .addFilterBefore(new AuthRateLimitFilter(attempts),JwtFilter.class)
   // After authorization (and therefore after authentication and CSRF
   // validation): replays never bypass security, and rejected requests
   // are never stored. Not a @Component, so Boot does not also register
   // it as a plain servlet filter outside the security chain.
   .addFilterAfter(new IdempotencyFilter(idempotencyStore,idempotencyProperties),AuthorizationFilter.class);
  return http.build();
 }
}
