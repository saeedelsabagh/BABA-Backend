package com.baba.security;

import com.baba.entity.Customer;
import com.baba.Service.TransactionService;
import com.baba.entity.Transaction;
import com.baba.entity.User;
import com.baba.enums.CustomerCategory;
import com.baba.enums.PaymentMethod;
import com.baba.enums.Role;
import com.baba.enums.TransactionType;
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
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:customer_transaction_pagination;MODE=MySQL;DB_CLOSE_DELAY=-1")
class CustomerTransactionPaginationTests {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transaction;
    @Autowired Environment environment;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtService jwt;
    @Autowired TransactionService transactionService;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void pagesTransactionsInDatabaseAndPreservesCustomerTotals() throws Exception {
        String token = jwt.issue(users.saveAndFlush(new User("Transaction page admin",
                "transaction-page@example.test", passwords.encode("Admin123"), Role.ADMIN)));
        long[] ids = transaction.execute(ignored -> {
            Customer first = customer("First transaction customer");
            Customer second = customer("Second transaction customer");
            LocalDateTime start = LocalDateTime.of(2026, 1, 1, 10, 0);
            Transaction oldest = row(first, TransactionType.INCOME, "10", start);
            Transaction middle = row(first, TransactionType.EXPENSE, "20", start.plusDays(1));
            Transaction newerTie = row(first, TransactionType.INCOME, "30", start.plusDays(1));
            Transaction newest = row(first, TransactionType.EXPENSE, "40", start.plusDays(2));
            row(second, TransactionType.INCOME, "50", start.plusDays(2));
            em.flush();
            return new long[]{first.getId(), oldest.getId(), middle.getId(), newerTie.getId(), newest.getId()};
        });

        String path = "/api/customers/" + ids[0] + "/transactions";
        JsonNode firstPage = get(path + "?page=0&size=2", token);
        assertEquals(4, firstPage.get("totalElements").asLong());
        assertEquals(2, firstPage.get("totalPages").asInt());
        assertEquals(ids[4], firstPage.get("content").get(0).get("id").asLong());
        assertEquals(ids[3], firstPage.get("content").get(1).get("id").asLong());
        assertEquals(ids[0], firstPage.get("content").get(0).get("customerId").asLong());
        assertTrue(firstPage.get("hasNext").asBoolean());
        JsonNode next = get(path + "?page=1&size=2", token);
        assertEquals(ids[2], next.get("content").get(0).get("id").asLong());
        assertEquals(ids[1], next.get("content").get(1).get("id").asLong());
        assertFalse(next.get("hasNext").asBoolean());
        assertEquals(1, get(path + "?page=-3&size=-2", token).get("size").asInt());
        assertEquals(0, get(path + "?page=-3&size=-2", token).get("page").asInt());
        assertEquals(100, get(path + "?size=999", token).get("size").asInt());

        assertNotNull(transactionService.getCustomerTransactionSummary(ids[0], null, null));
        JsonNode summary = get(path + "/summary", token);
        assertEquals(4, summary.get("count").asLong());
        assertEquals(40, summary.get("received").decimalValue().intValue());
        assertEquals(60, summary.get("spent").decimalValue().intValue());
        String filter = "?fromDate=2026-01-02&toDate=2026-01-02";
        JsonNode filtered = get(path + filter, token);
        assertEquals(2, filtered.get("totalElements").asLong());
        assertEquals(ids[3], filtered.get("content").get(0).get("id").asLong());
        JsonNode filteredSummary = get(path + "/summary" + filter, token);
        assertEquals(2, filteredSummary.get("count").asLong());
        assertEquals(30, filteredSummary.get("received").decimalValue().intValue());
        assertEquals(20, filteredSummary.get("spent").decimalValue().intValue());
        assertEquals(404, call("/api/customers/999999/transactions", token).statusCode());
    }

    private Customer customer(String name) {
        Customer value = new Customer(); value.setName(name);
        value.setCategory(CustomerCategory.BIG_WHOLESALE); em.persist(value); return value;
    }

    private Transaction row(Customer customer, TransactionType type, String amount, LocalDateTime createdAt) {
        Transaction value = new Transaction(); value.setCustomer(customer);
        value.setType(type); value.setPaymentMethod(PaymentMethod.CASH);
        value.setAmount(new BigDecimal(amount)); value.setCreatedAt(createdAt);
        em.persist(value); return value;
    }

    private HttpResponse<String> call(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:"
                + environment.getProperty("local.server.port") + path))
                .header("Authorization", "Bearer " + token).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode get(String path, String token) throws Exception {
        var response = call(path, token);
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body());
    }
}
