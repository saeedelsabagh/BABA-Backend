package com.baba.security;
import com.baba.repository.UserRepository;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.io.IOException;
import java.util.List;
public class JwtFilter extends OncePerRequestFilter {
 private final JwtService jwt;private final UserRepository users;private final SessionCookie cookies;
 public JwtFilter(JwtService jwt,UserRepository users,SessionCookie cookies){this.jwt=jwt;this.users=users;this.cookies=cookies;}
 @Override protected boolean shouldNotFilter(HttpServletRequest request){return List.of("/api/auth/login","/api/auth/register","/api/auth/csrf").contains(request.getServletPath());}
 protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
  String header=req.getHeader("Authorization"),raw=SessionCookie.read(req);
  if(header!=null||raw!=null){
   try{
    if(header!=null){if(!header.startsWith("Bearer ")||header.length()>8192)throw new IllegalArgumentException();raw=header.substring(7);}
    var token=jwt.verify(raw);
    var user=users.findById(Long.valueOf(token.getSubject())).orElseThrow(IllegalArgumentException::new);
    Number version=token.getClaim("version");
    if(!user.isEnabled()||version==null||version.longValue()!=user.getTokenVersion())throw new IllegalArgumentException();
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user.getEmail(),null,List.of(new SimpleGrantedAuthority("ROLE_"+user.getRole().name()))));
    req.setAttribute("baba.session.expiresAt",token.getExpiresAt());
   }catch(org.springframework.security.oauth2.jwt.JwtException|IllegalArgumentException e){
    SecurityContextHolder.clearContext();cookies.clear(req,res);
    if(!"/api/auth/session".equals(req.getServletPath())){SecurityExceptionHandler.write(res,401,"انتهت الجلسة أو رمز الدخول غير صالح.");return;}
   }
  }
  chain.doFilter(req,res);
 }
}
