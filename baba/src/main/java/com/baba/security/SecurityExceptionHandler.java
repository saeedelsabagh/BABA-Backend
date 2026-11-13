package com.baba.security;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.*;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
@Component
public class SecurityExceptionHandler implements AuthenticationEntryPoint,AccessDeniedHandler {
 public void commence(HttpServletRequest req,HttpServletResponse res,AuthenticationException e)throws IOException{write(res,401,"يرجى تسجيل الدخول مرة أخرى.");}
 public void handle(HttpServletRequest req,HttpServletResponse res,AccessDeniedException e)throws IOException{write(res,403,"ليست لديك صلاحية لتنفيذ هذا الإجراء.");}
 public static void write(HttpServletResponse res,int status,String message)throws IOException{
  res.setStatus(status);res.setContentType("application/json");res.setCharacterEncoding("UTF-8");
  res.getWriter().write("{\"status\":"+status+",\"message\":\""+message+"\"}");
 }
}
