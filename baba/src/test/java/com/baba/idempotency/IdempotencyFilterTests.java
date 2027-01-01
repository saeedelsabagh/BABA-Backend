package com.baba.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Filter-level tests with an in-memory store: execution counts, replay,
 * hash mismatch, non-storable statuses, in-progress duplicates,
 * multipart hashing across boundaries, and the exclusion list. The
 * real store and the full security chain are covered by
 * {@link IdempotencyIntegrationTests}.
 */
class IdempotencyFilterTests {

    /** In-memory stand-in with the same reserve/complete/release semantics. */
    static class FakeStore extends IdempotencyStore {
        private final Map<String, Entry> rows = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong();

        FakeStore() {
            super(null, mock(PlatformTransactionManager.class));
        }

        private static String slot(String u, String m, String p, String k) {
            return u + "|" + m + "|" + p + "|" + k;
        }

        void seed(String u, String m, String p, String k, Entry entry) {
            rows.put(slot(u, m, p, k), entry);
        }

        @Override
        public synchronized Reservation tryReserve(String u, String m, String p, String k, String hash) {
            Entry existing = rows.get(slot(u, m, p, k));
            if (existing != null) return new Reservation(false, existing);
            Entry entry = new Entry(ids.incrementAndGet(), hash, null, null, Instant.now());
            rows.put(slot(u, m, p, k), entry);
            return new Reservation(true, entry);
        }

        @Override
        public Entry find(String u, String m, String p, String k) {
            return rows.get(slot(u, m, p, k));
        }

        @Override
        public synchronized void complete(long id, int status, String body) {
            rows.replaceAll((slot, entry) -> entry.id() == id && !entry.completed()
                    ? new Entry(id, entry.requestHash(), status, body, entry.createdAt())
                    : entry);
        }

        @Override
        public synchronized void release(long id) {
            rows.values().removeIf(entry -> entry.id() == id && !entry.completed());
        }

        @Override
        public synchronized boolean deleteStaleReservation(long id, Instant cutoff) {
            return rows.values().removeIf(entry -> entry.id() == id && !entry.completed()
                    && entry.createdAt().isBefore(cutoff));
        }
    }

    private FakeStore store;
    private IdempotencyFilter filter;
    private final AtomicInteger executions = new AtomicInteger();
    private final AtomicReference<String> lastRequestBody = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        store = new FakeStore();
        filter = new IdempotencyFilter(store, properties(Duration.ofSeconds(3)));
        executions.set(0);
        authenticate("user@example.test");
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static IdempotencyProperties properties(Duration waitTimeout) {
        return new IdempotencyProperties(waitTimeout, Duration.ofMillis(20),
                Duration.ofMinutes(5), 16 * 1024 * 1024, Duration.ofDays(7));
    }

    private static void authenticate(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    private MockHttpServletRequest request(String method, String path, String key, String body) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        if (key != null) request.addHeader(IdempotencyFilter.HEADER, key);
        request.setContentType("application/json");
        if (body != null) request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    /** Chain that echoes an execution counter as a JSON body. */
    private FilterChain chain(int status) {
        return (req, res) -> {
            int execution = executions.incrementAndGet();
            lastRequestBody.set(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            HttpServletResponse response = (HttpServletResponse) res;
            response.setStatus(status);
            response.setContentType("application/json");
            response.getWriter().write("{\"execution\":" + execution + "}");
        };
    }

    private MockHttpServletResponse run(MockHttpServletRequest request, FilterChain chain)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void sameKeyAndBodyExecutesOnceAndReplays() throws Exception {
        var first = run(request("POST", "/api/invoices", "key-1", "{\"total\":10}"), chain(201));
        var second = run(request("POST", "/api/invoices", "key-1", "{\"total\":10}"), chain(201));

        assertEquals(1, executions.get());
        assertEquals(201, first.getStatus());
        assertEquals(201, second.getStatus());
        assertEquals(first.getContentAsString(), second.getContentAsString());
        assertEquals("true", second.getHeader(IdempotencyFilter.REPLAYED_HEADER));
        assertEquals("{\"total\":10}", lastRequestBody.get());
    }

    /**
     * Regression: the CSRF cookie rides on ordinary responses, so a
     * Set-Cookie header must not stop the response being stored —
     * otherwise the reservation is released and every concurrent
     * duplicate re-executes. The stored replay must not carry the
     * cookie either: headers are never stored or replayed.
     */
    @Test
    void concurrentDuplicatesWithSetCookieExecuteOnce() throws Exception {
        FilterChain cookieChain = (req, res) -> {
            int execution = executions.incrementAndGet();
            try {
                Thread.sleep(200);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            HttpServletResponse response = (HttpServletResponse) res;
            response.setStatus(201);
            response.setContentType("application/json");
            response.addHeader("Set-Cookie", "XSRF-TOKEN=test-token; Path=/");
            response.getWriter().write("{\"execution\":" + execution + "}");
        };

        int duplicates = 10;
        var pool = Executors.newFixedThreadPool(duplicates);
        var start = new CountDownLatch(1);
        try {
            List<Future<MockHttpServletResponse>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < duplicates; i++) {
                futures.add(pool.submit(() -> {
                    authenticate("user@example.test");
                    start.await();
                    return run(request("POST", "/api/invoices", "key-cookie", "{\"total\":10}"),
                            cookieChain);
                }));
            }
            start.countDown();
            int replayed = 0;
            for (var future : futures) {
                var response = future.get(10, TimeUnit.SECONDS);
                assertEquals(201, response.getStatus());
                assertEquals("{\"execution\":1}", response.getContentAsString());
                if ("true".equals(response.getHeader(IdempotencyFilter.REPLAYED_HEADER))) {
                    replayed++;
                    assertEquals(null, response.getHeader("Set-Cookie"),
                            "replayed response must not carry the original cookie");
                } else {
                    assertTrue(response.getHeader("Set-Cookie") != null,
                            "the executing response keeps its own cookie");
                }
            }
            assertEquals(1, executions.get());
            assertEquals(duplicates - 1, replayed);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void sameKeyWithDifferentBodyIs409AndDoesNotExecute() throws Exception {
        run(request("POST", "/api/invoices", "key-2", "{\"total\":10}"), chain(201));
        var conflict = run(request("POST", "/api/invoices", "key-2", "{\"total\":99}"), chain(201));

        assertEquals(1, executions.get());
        assertEquals(409, conflict.getStatus());
        assertTrue(conflict.getContentAsString(StandardCharsets.UTF_8)
                .contains("IDEMPOTENCY_KEY_REUSED"));
        assertTrue(conflict.getContentAsString(StandardCharsets.UTF_8).contains("مفتاح"));
    }

    @Test
    void withoutKeyExecutesEveryTime() throws Exception {
        run(request("POST", "/api/invoices", null, "{\"total\":10}"), chain(201));
        run(request("POST", "/api/invoices", null, "{\"total\":10}"), chain(201));
        assertEquals(2, executions.get());
    }

    @Test
    void serverErrorIsNotStoredAndRetryExecutes() throws Exception {
        var failed = run(request("POST", "/api/invoices", "key-3", "{}"), chain(500));
        var retried = run(request("POST", "/api/invoices", "key-3", "{}"), chain(201));
        var replayed = run(request("POST", "/api/invoices", "key-3", "{}"), chain(201));

        assertEquals(500, failed.getStatus());
        assertEquals(201, retried.getStatus());
        assertEquals(2, executions.get());
        assertEquals(retried.getContentAsString(), replayed.getContentAsString());
    }

    @Test
    void deterministicClientErrorIsStoredButRateLimitIsNot() throws Exception {
        run(request("POST", "/api/invoices", "key-4", "{}"), chain(400));
        var replayed = run(request("POST", "/api/invoices", "key-4", "{}"), chain(400));
        assertEquals(1, executions.get());
        assertEquals(400, replayed.getStatus());

        run(request("POST", "/api/invoices", "key-5", "{}"), chain(429));
        run(request("POST", "/api/invoices", "key-5", "{}"), chain(201));
        assertEquals(3, executions.get());
    }

    @Test
    void duplicateWhileInProgressWaitsAndReplays() throws Exception {
        String hash = IdempotencyFilter.hash(
                request("POST", "/api/invoices", "key-6", "{}"), "{}".getBytes(StandardCharsets.UTF_8), null);
        var reservation = store.tryReserve("user@example.test", "POST", "/api/invoices", "key-6", hash);
        assertTrue(reservation.reserved());
        var scheduler = Executors.newSingleThreadScheduledExecutor();
        try {
            scheduler.schedule(() -> store.complete(reservation.entry().id(), 201,
                    "{\"execution\":1}"), 200, TimeUnit.MILLISECONDS);
            var duplicate = run(request("POST", "/api/invoices", "key-6", "{}"), chain(201));
            assertEquals(0, executions.get());
            assertEquals(201, duplicate.getStatus());
            assertEquals("{\"execution\":1}", duplicate.getContentAsString());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void duplicateWhileInProgressTimesOutWithRetryable409() throws Exception {
        filter = new IdempotencyFilter(store, properties(Duration.ofMillis(300)));
        String hash = IdempotencyFilter.hash(
                request("POST", "/api/invoices", "key-7", "{}"), "{}".getBytes(StandardCharsets.UTF_8), null);
        store.tryReserve("user@example.test", "POST", "/api/invoices", "key-7", hash);

        var duplicate = run(request("POST", "/api/invoices", "key-7", "{}"), chain(201));
        assertEquals(0, executions.get());
        assertEquals(409, duplicate.getStatus());
        assertEquals("2", duplicate.getHeader("Retry-After"));
        assertTrue(duplicate.getContentAsString(StandardCharsets.UTF_8)
                .contains("IDEMPOTENCY_IN_PROGRESS"));
    }

    @Test
    void abandonedReservationIsTakenOver() throws Exception {
        String hash = IdempotencyFilter.hash(
                request("POST", "/api/invoices", "key-8", "{}"), "{}".getBytes(StandardCharsets.UTF_8), null);
        store.seed("user@example.test", "POST", "/api/invoices", "key-8",
                new IdempotencyStore.Entry(999, hash, null, null,
                        Instant.now().minus(Duration.ofMinutes(30))));

        var response = run(request("POST", "/api/invoices", "key-8", "{}"), chain(201));
        assertEquals(1, executions.get());
        assertEquals(201, response.getStatus());
    }

    @Test
    void keyIsScopedToTheAuthenticatedUser() throws Exception {
        run(request("POST", "/api/invoices", "key-9", "{}"), chain(201));
        authenticate("other@example.test");
        run(request("POST", "/api/invoices", "key-9", "{}"), chain(201));
        assertEquals(2, executions.get());
    }

    @Test
    void multipartRetryWithNewBoundaryReplaysAndPartsReachTheChain() throws Exception {
        AtomicReference<String> seenParts = new AtomicReference<>();
        FilterChain multipartChain = (req, res) -> {
            executions.incrementAndGet();
            var parts = ((HttpServletRequest) req).getParts();
            StringBuilder seen = new StringBuilder();
            for (var part : parts) {
                seen.append(part.getName()).append('=')
                        .append(new String(part.getInputStream().readAllBytes(), StandardCharsets.UTF_8))
                        .append(';');
            }
            seenParts.set(seen.toString());
            HttpServletResponse response = (HttpServletResponse) res;
            response.setStatus(201);
            response.setContentType("application/json");
            response.getWriter().write("{\"ok\":true}");
        };

        var first = run(multipartRequest("boundary-one"), multipartChain);
        var second = run(multipartRequest("boundary-two-different"), multipartChain);

        assertEquals(1, executions.get());
        assertEquals(201, first.getStatus());
        assertEquals(201, second.getStatus());
        assertEquals("true", second.getHeader(IdempotencyFilter.REPLAYED_HEADER));
        assertEquals("transaction={\"amount\":5};receipt=JPEGDATA;", seenParts.get());
    }

    private MockHttpServletRequest multipartRequest(String boundary) {
        String body = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"transaction\"\r\n"
                + "Content-Type: application/json\r\n\r\n"
                + "{\"amount\":5}\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"receipt\"; filename=\"receipt.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n"
                + "JPEGDATA\r\n"
                + "--" + boundary + "--\r\n";
        MockHttpServletRequest request = request("POST", "/api/transactions", "key-10", null);
        request.setContentType("multipart/form-data; boundary=" + boundary);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Test
    void invalidKeyIsRejectedWithoutExecuting() throws Exception {
        var response = run(request("POST", "/api/invoices", "has spaces in it", "{}"), chain(201));
        assertEquals(0, executions.get());
        assertEquals(400, response.getStatus());
    }

    @Test
    void deleteWithEmpty204Replays() throws Exception {
        FilterChain noContent = (req, res) -> {
            executions.incrementAndGet();
            ((HttpServletResponse) res).setStatus(204);
        };
        var first = run(request("DELETE", "/api/invoices/5", "key-11", null), noContent);
        var second = run(request("DELETE", "/api/invoices/5", "key-11", null), noContent);
        assertEquals(1, executions.get());
        assertEquals(204, first.getStatus());
        assertEquals(204, second.getStatus());
        assertEquals("true", second.getHeader(IdempotencyFilter.REPLAYED_HEADER));
    }

    @Test
    void differentQueryStringWithSameKeyIs409() throws Exception {
        run(request("POST", "/api/invoices", "key-12", "{}"), chain(201));
        MockHttpServletRequest other = request("POST", "/api/invoices", "key-12", "{}");
        other.setQueryString("force=true");
        var conflict = run(other, chain(201));
        assertEquals(1, executions.get());
        assertEquals(409, conflict.getStatus());
    }

    @Test
    void overLimitBodyIs413WithoutExecuting() throws Exception {
        filter = new IdempotencyFilter(store, new IdempotencyProperties(
                Duration.ofSeconds(3), Duration.ofMillis(20), Duration.ofMinutes(5),
                8, Duration.ofDays(7)));
        var response = run(request("POST", "/api/invoices", "key-13", "{\"total\":12345}"), chain(201));
        assertEquals(0, executions.get());
        assertEquals(413, response.getStatus());
    }

    @Test
    void storeUnavailableExecutesWithoutProtection() throws Exception {
        IdempotencyStore broken = new FakeStore() {
            @Override
            public Reservation tryReserve(String u, String m, String p, String k, String hash) {
                throw new StoreUnavailableException(new RuntimeException("table missing"));
            }
        };
        filter = new IdempotencyFilter(broken, properties(Duration.ofSeconds(3)));
        var response = run(request("POST", "/api/invoices", "key-14", "{}"), chain(201));
        assertEquals(1, executions.get());
        assertEquals(201, response.getStatus());
    }

    @Test
    void executionFailureReleasesTheKey() throws Exception {
        FilterChain failing = (req, res) -> {
            executions.incrementAndGet();
            throw new jakarta.servlet.ServletException("boom");
        };
        try {
            run(request("POST", "/api/invoices", "key-15", "{}"), failing);
            throw new AssertionError("expected ServletException");
        } catch (jakarta.servlet.ServletException expected) {
            // reservation must have been released
        }
        var retried = run(request("POST", "/api/invoices", "key-15", "{}"), chain(201));
        assertEquals(2, executions.get());
        assertEquals(201, retried.getStatus());
    }

    @Test
    void exclusionsPassThrough() {
        assertFalse(IdempotencyFilter.isApplicable(request("GET", "/api/invoices", "k", null)));
        assertFalse(IdempotencyFilter.isApplicable(request("POST", "/api/invoices", null, "{}")));
        assertFalse(IdempotencyFilter.isApplicable(request("POST", "/api/auth/login", "k", "{}")));
        assertFalse(IdempotencyFilter.isApplicable(request("POST", "/api/auth/register", "k", "{}")));
        assertFalse(IdempotencyFilter.isApplicable(request("POST", "/api/auth/logout", "k", null)));
        assertFalse(IdempotencyFilter.isApplicable(request("POST", "/api/admin/backups", "k", null)));
        assertFalse(IdempotencyFilter.isApplicable(
                request("POST", "/api/admin/backups/devices", "k", null)));
        assertFalse(IdempotencyFilter.isApplicable(
                request("POST", "/api/admin/registration-codes", "k", "{}")));
        assertFalse(IdempotencyFilter.isApplicable(
                request("PUT", "/api/admin/users/5/credentials", "k", "{}")));
        assertTrue(IdempotencyFilter.isApplicable(request("POST", "/api/invoices", "k", "{}")));
        assertTrue(IdempotencyFilter.isApplicable(request("DELETE", "/api/invoices/5", "k", null)));
        assertTrue(IdempotencyFilter.isApplicable(request("PATCH", "/api/external-manufacturing/5/status", "k", "{}")));
    }
}
