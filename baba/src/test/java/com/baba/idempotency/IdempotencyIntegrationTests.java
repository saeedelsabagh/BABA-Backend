package com.baba.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baba.repository.IdempotencyKeyRepository;
import com.baba.repository.UserRepository;
import com.baba.repository.WarehouseRepository;
import com.baba.security.JwtService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end idempotency through the real security chain (MockMvc, no
 * network): the same key executes once and replays, a reused key with
 * a different body is 409, no key behaves as before, and the real
 * store admits exactly one of many concurrent reservations.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IdempotencyIntegrationTests {

    private static final String MARKER = "Idemtest" + Long.toHexString(System.nanoTime());

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired WarehouseRepository warehouses;
    @Autowired IdempotencyKeyRepository keys;
    @Autowired IdempotencyStore store;

    private final JsonMapper json = JsonMapper.builder().build();
    private final List<String> createdWarehouseNames = new ArrayList<>();
    private final List<String> usedKeys = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        createdWarehouseNames.forEach(name -> warehouses.findByName(name)
                .ifPresent(warehouse -> warehouses.deleteById(warehouse.getId())));
        keys.findAll().stream()
                .filter(row -> usedKeys.contains(row.getIdempotencyKey())
                        || row.getUsername().startsWith(MARKER))
                .forEach(row -> keys.deleteById(row.getId()));
    }

    private String adminToken() {
        return jwt.issue(users.findByEmail("admin@example.test").orElseThrow());
    }

    private long createWarehouse(String token, String key, String name) throws Exception {
        createdWarehouseNames.add(name);
        var request = post("/api/warehouses")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}");
        if (key != null) {
            usedKeys.add(key);
            request.header(IdempotencyFilter.HEADER, key);
        }
        String body = mvc.perform(request)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    @Test
    void sameKeyCreatesOneWarehouseAndReplaysTheResponse() throws Exception {
        String token = adminToken();
        String key = UUID.randomUUID().toString();
        String name = MARKER + " warehouse";

        long firstId = createWarehouse(token, key, name);

        var replay = mvc.perform(post("/api/warehouses")
                        .header("Authorization", "Bearer " + token)
                        .header(IdempotencyFilter.HEADER, key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"))
                .andReturn().getResponse().getContentAsString();
        assertEquals(firstId, json.readTree(replay).get("id").asLong());
        assertEquals(1, warehouses.findAll().stream()
                .filter(warehouse -> name.equals(warehouse.getName())).count());
    }

    @Test
    void sameKeyWithDifferentBodyIs409() throws Exception {
        String token = adminToken();
        String key = UUID.randomUUID().toString();
        createWarehouse(token, key, MARKER + " first");

        mvc.perform(post("/api/warehouses")
                        .header("Authorization", "Bearer " + token)
                        .header(IdempotencyFilter.HEADER, key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + MARKER + " second\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertFalse(warehouses.existsByName(MARKER + " second"));
    }

    @Test
    void withoutKeyBehavesAsBefore() throws Exception {
        String token = adminToken();
        long first = createWarehouse(token, null, MARKER + " plain one");
        long second = createWarehouse(token, null, MARKER + " plain two");
        assertNotEquals(first, second);
    }

    @Test
    void replayStillPassesSecurity() throws Exception {
        String token = adminToken();
        String key = UUID.randomUUID().toString();
        String name = MARKER + " guarded";
        createWarehouse(token, key, name);

        mvc.perform(post("/api/warehouses")
                        .header(IdempotencyFilter.HEADER, key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                // Rejected by security (CSRF/authentication) before the
                // idempotency filter can replay anything.
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsWasteSummaryExposesKeywordAndTotals() throws Exception {
        mvc.perform(get("/api/returns-waste/summary")
                        .header("Authorization", "Bearer " + adminToken())
                        .param("keyword", MARKER + "-no-match"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnsCount").value(0))
                .andExpect(jsonPath("$.wasteCount").value(0))
                .andExpect(jsonPath("$.wasteTotalValue").exists())
                .andExpect(jsonPath("$.returnsTotalValue").exists())
                .andExpect(jsonPath("$.operationsTotalValue").exists());
    }

    @Test
    void storeAdmitsExactlyOneConcurrentReservation() throws Exception {
        String username = MARKER + "@example.test";
        String key = UUID.randomUUID().toString();
        usedKeys.add(key);
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        var pool = Executors.newFixedThreadPool(threads);
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return store.tryReserve(username, "POST", "/api/invoices", key, "hash")
                            .reserved();
                }));
            }
            start.countDown();
            long reserved = 0;
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) reserved++;
            }
            assertEquals(1, reserved);
        } finally {
            pool.shutdownNow();
        }

        var existing = store.find(username, "POST", "/api/invoices", key);
        assertTrue(existing != null && !existing.completed());
        store.complete(existing.id(), 201, "{\"ok\":true}");
        var completed = store.find(username, "POST", "/api/invoices", key);
        assertEquals(201, completed.responseStatus());
        assertEquals("{\"ok\":true}", completed.responseBody());

        // Retention cleanup removes rows older than the cutoff.
        assertTrue(store.deleteCreatedBefore(Instant.now().plusSeconds(60)) >= 1);
        assertEquals(null, store.find(username, "POST", "/api/invoices", key));
    }
}
