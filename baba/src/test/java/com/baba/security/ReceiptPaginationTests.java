package com.baba.security;

import com.baba.entity.Customer;
import com.baba.entity.Receipt;
import com.baba.entity.User;
import com.baba.enums.CustomerCategory;
import com.baba.enums.PaymentMethod;
import com.baba.enums.Role;
import com.baba.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:receipt_pagination_tests;MODE=MySQL;DB_CLOSE_DELAY=-1")
class ReceiptPaginationTests {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transaction;
    @Autowired Environment environment;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtService jwt;

    @Test
    void receiptPagesSortByDateAndIdAndKeepExistingListEndpoints() throws Exception {
        String token = jwt.issue(users.saveAndFlush(new User("Receipt admin", "receipt-page@example.test",
                passwords.encode("Admin123"), Role.ADMIN)));
        long[] ids = transaction.execute(ignored -> {
            Customer first = customer("First receipt customer");
            Customer second = customer("Second receipt customer");
            LocalDateTime start = LocalDateTime.of(2026, 1, 1, 10, 0);
            Receipt oldest = receipt(first, start);
            Receipt middle = receipt(first, start.plusHours(1));
            Receipt newerTie = receipt(first, start.plusHours(1));
            Receipt newest = receipt(first, start.plusHours(2));
            Receipt other = receipt(second, start.plusHours(2));
            em.flush();
            return new long[]{first.getId(), oldest.getId(), middle.getId(), newerTie.getId(),
                    newest.getId(), other.getId()};
        });

        JsonNode global = get("/api/receipts/page?page=0&size=2", token);
        assertEquals(5, global.get("totalElements").asLong());
        assertEquals(3, global.get("totalPages").asInt());
        assertEquals(2, global.get("content").size());
        assertEquals(ids[5], global.get("content").get(0).get("id").asLong());
        assertEquals(ids[4], global.get("content").get(1).get("id").asLong());
        assertTrue(global.get("hasNext").asBoolean());
        assertEquals(ids[3], get("/api/receipts/page?page=1&size=2", token)
                .get("content").get(0).get("id").asLong());

        String customerPath = "/api/customers/" + ids[0] + "/receipts";
        JsonNode customerPage = get(customerPath + "/page?page=0&size=2", token);
        assertEquals(4, customerPage.get("totalElements").asLong());
        assertEquals(ids[4], customerPage.get("content").get(0).get("id").asLong());
        assertEquals(ids[3], customerPage.get("content").get(1).get("id").asLong());
        JsonNode next = get(customerPath + "/page?page=1&size=2", token);
        assertEquals(ids[2], next.get("content").get(0).get("id").asLong());
        assertEquals(ids[1], next.get("content").get(1).get("id").asLong());
        assertFalse(next.get("hasNext").asBoolean());
        assertEquals(5, get("/api/receipts", token).size());
        assertEquals(4, get(customerPath, token).size());
    }

    private Customer customer(String name) {
        Customer value = new Customer(); value.setName(name);
        value.setCategory(CustomerCategory.MEDIUM_WHOLESALE); em.persist(value); return value;
    }

    private Receipt receipt(Customer customer, LocalDateTime createdAt) {
        Receipt value = new Receipt(); value.setCustomer(customer);
        value.setReceiptNumber("PAGE-" + System.nanoTime());
        value.setAmount(BigDecimal.TEN); value.setPaymentMethod(PaymentMethod.CASH);
        value.setCreatedAt(createdAt); em.persist(value); return value;
    }

    private JsonNode get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:"
                + environment.getProperty("local.server.port") + path))
                .header("Authorization", "Bearer " + token).GET().build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        return JsonMapper.builder().build().readTree(response.body());
    }
}
