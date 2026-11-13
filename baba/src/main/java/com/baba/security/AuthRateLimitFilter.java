package com.baba.security;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
public class AuthRateLimitFilter extends OncePerRequestFilter {
 private record Window(long start,int count){}
 private final ConcurrentHashMap<String,Window> windows=new ConcurrentHashMap<>();
 private static final long WINDOW=60000;
 private final int maxAttempts;
 public AuthRateLimitFilter(int maxAttempts){if(maxAttempts<1)throw new IllegalArgumentException();this.maxAttempts=maxAttempts;}
 protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
  String path=req.getServletPath();
  if(("POST".equals(req.getMethod())&&(path.equals("/api/auth/login")||path.equals("/api/auth/register"))) || ("PUT".equals(req.getMethod())&&path.startsWith("/api/admin/users/")&&path.endsWith("/credentials"))){
   long now=System.currentTimeMillis();
   // Trust the socket address only; do not accept a spoofable forwarded header.
   String key=req.getRemoteAddr();
   if(windows.size()>10000){windows.entrySet().removeIf(e->now-e.getValue().start()>=WINDOW);if(windows.size()>10000&&!windows.containsKey(key)){res.setHeader("Retry-After","60");SecurityExceptionHandler.write(res,429,"حاول مرة أخرى بعد دقيقة.");return;}}
   Window w=windows.compute(key,(k,v)->v==null||now-v.start()>=WINDOW?new Window(now,1):new Window(v.start(),v.count()+1));
   if(w.count()>maxAttempts){res.setHeader("Retry-After","60");SecurityExceptionHandler.write(res,429,"محاولات كثيرة. حاول مرة أخرى بعد دقيقة.");return;}
  }
  chain.doFilter(req,res);
 }
}
