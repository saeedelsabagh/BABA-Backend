package com.baba.controller;
import com.baba.Service.AuthService;
import com.baba.dto.AuthDTO.*;
import com.baba.security.*;
import jakarta.validation.Valid;
import jakarta.servlet.http.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.web.csrf.CsrfToken;
import java.security.Principal;
import java.time.Instant;
@RestController @RequestMapping("/api/auth")
public class AuthController {
 private final AuthService auth;private final SessionCookie cookies;private final JwtService jwt;
 public AuthController(AuthService auth,SessionCookie cookies,JwtService jwt){this.auth=auth;this.cookies=cookies;this.jwt=jwt;}
 public record BrowserSession(UserView user,Instant expiresAt){}
 public record CsrfView(String token){}
 @GetMapping("/csrf") public ResponseEntity<CsrfView> csrf(CsrfToken token){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CsrfView(token.getToken()));}
 @PostMapping("/register") public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest req,HttpServletRequest request,HttpServletResponse response){return authenticated(auth.register(req),request,response,HttpStatus.CREATED);}
 @PostMapping("/login") public ResponseEntity<?> login(@Valid @RequestBody LoginRequest req,HttpServletRequest request,HttpServletResponse response){return authenticated(auth.login(req),request,response,HttpStatus.OK);}
 private ResponseEntity<?> authenticated(AuthResponse session,HttpServletRequest request,HttpServletResponse response,HttpStatus status){
  if("cookie".equals(request.getHeader("X-BABA-Session"))){
   var expiresAt=jwt.verify(session.token()).getExpiresAt();cookies.set(request,response,session.token(),session.expiresIn());
   return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new BrowserSession(session.user(),expiresAt));
  }
  return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(session);
 }
 @GetMapping("/session") public ResponseEntity<?> session(Principal principal,HttpServletRequest request){
  if(principal==null)return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new BrowserSession(auth.me(principal.getName()),(Instant)request.getAttribute("baba.session.expiresAt")));
 }
 @GetMapping("/me") public UserView me(Principal p){return auth.me(p.getName());}
 @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT) public void logout(Principal p,HttpServletRequest request,HttpServletResponse response){auth.logout(p.getName());cookies.clear(request,response);}
}
