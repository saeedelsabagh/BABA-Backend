package com.baba.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;

@Component
public class SecurityExceptionHandler implements AuthenticationEntryPoint, AccessDeniedHandler {
    @Override
    public void commence(HttpServletRequest req, HttpServletResponse res, AuthenticationException e) throws IOException {
        write(res, 401, "يرجى تسجيل الدخول مرة أخرى.");
    }

    @Override
    public void handle(HttpServletRequest req, HttpServletResponse res, AccessDeniedException e) throws IOException {
        if (e instanceof CsrfException) {
            write(res, 403, "انتهت جلسة الحماية. أعد المحاولة.", "CSRF_INVALID");
            return;
        }
        write(res, 403, "ليست لديك صلاحية لتنفيذ هذا الإجراء.");
    }

    public static void write(HttpServletResponse res, int status, String message) throws IOException {
        write(res, status, message, null);
    }

    private static void write(HttpServletResponse res, int status, String message, String code) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.setCharacterEncoding("UTF-8");
        String errorCode = code == null ? "" : ",\"code\":\"" + code + "\"";
        res.getWriter().write("{\"status\":" + status + errorCode + ",\"message\":\"" + message + "\"}");
    }
}
