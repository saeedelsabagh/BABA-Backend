package com.baba.security;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import java.time.Duration;
@Component
public class SessionCookie {
 public static final String NAME="BABA_SESSION";
 private final boolean secure;
 public SessionCookie(@Value("${app.security.cookie-secure:false}") boolean secure){this.secure=secure;}
 public void set(HttpServletRequest request,HttpServletResponse response,String token,long seconds){
  response.addHeader(HttpHeaders.SET_COOKIE,ResponseCookie.from(NAME,token).httpOnly(true).secure(secure||request.isSecure()).sameSite("Lax").path("/api").maxAge(Duration.ofSeconds(seconds)).build().toString());
 }
 public void clear(HttpServletRequest request,HttpServletResponse response){set(request,response,"",0);}
 public static String read(HttpServletRequest request){if(request.getCookies()!=null)for(Cookie cookie:request.getCookies())if(NAME.equals(cookie.getName()))return cookie.getValue();return null;}
}
