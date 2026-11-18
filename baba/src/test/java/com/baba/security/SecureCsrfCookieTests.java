package com.baba.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.security.cookie-secure=true")
class SecureCsrfCookieTests {
    @Autowired Environment environment;

    @Test void csrfCookieIsSecureWhenSessionCookiesAreSecure() throws Exception {
        URI uri = URI.create("http://localhost:" + environment.getProperty("local.server.port") + "/api/auth/csrf");
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().allValues("Set-Cookie").stream()
                .anyMatch(value -> value.startsWith("BABA_CSRF=") && value.contains("; Secure")));
    }
}
