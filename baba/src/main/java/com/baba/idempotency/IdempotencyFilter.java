package com.baba.idempotency;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * General idempotency for mutating API requests carrying an
 * {@code Idempotency-Key} header.
 *
 * <p>Registered in {@code SecurityConfig} <em>after</em> Spring
 * Security's {@code AuthorizationFilter}, so authentication, CSRF
 * validation and URL authorization have already passed before this
 * filter runs — including for replays, which therefore never bypass
 * CSRF or authorization. The key is scoped to the authenticated
 * username, the method and the path.
 *
 * <p>Flow for an applicable request:
 * <ol>
 *   <li>Buffer the body (bounded) and hash method + path + query +
 *       body. Multipart bodies are hashed from their parsed parts, so
 *       the per-request boundary does not change the hash.</li>
 *   <li>Reserve the key by inserting a row in a short transaction.
 *       The unique constraint guarantees exactly one executor among
 *       concurrent duplicates.</li>
 *   <li>The executor runs the chain with the buffered request, then
 *       stores the response status and body (2xx and deterministic
 *       4xx) on the row before sending it. Response headers are never
 *       stored, so a {@code Set-Cookie} header (Spring Security sets
 *       the CSRF cookie on responses) neither blocks storage nor is
 *       replayed to a duplicate. 5xx and non-storable responses
 *       release the reservation so a retry executes again.</li>
 *   <li>A duplicate with the same hash replays the stored status and
 *       body without executing. The same key with a different hash is
 *       rejected 409. A duplicate arriving while the first request is
 *       still executing waits briefly, then either replays or is
 *       rejected 409 (retryable, {@code Retry-After}) — it never
 *       executes a second time.</li>
 * </ol>
 *
 * <p>Requests without the header, non-mutating requests, and the
 * excluded paths below pass through untouched. If the idempotency
 * table is unavailable (for example the SQL migration has not run yet)
 * the request still executes, without protection, and the failure is
 * logged — a missing table must not take the whole API down.
 */
public class IdempotencyFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotency-Replayed";

    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    /** 4xx that depend on auth/rate/timing state: a retry may succeed. */
    private static final Set<Integer> NON_STORABLE_STATUSES = Set.of(401, 403, 408, 429);
    /** response_body is TEXT (64 KB in MySQL); stay safely below it. */
    private static final int MAX_STORED_BODY_BYTES = 60_000;
    private static final int MAX_KEY_LENGTH = 128;
    private static final int MAX_PATH_LENGTH = 320;

    private final IdempotencyStore store;
    private final IdempotencyProperties properties;

    public IdempotencyFilter(IdempotencyStore store, IdempotencyProperties properties) {
        this.store = store;
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isApplicable(request);
    }

    /**
     * Whether this request is protected. Excluded: auth endpoints
     * (login/register/logout), backups (their own idempotency
     * mechanism, plus streaming downloads and device cookies),
     * registration codes (the response contains a one-time secret),
     * credential changes (the request contains a password, whose hash
     * must not be stored), and download/streaming paths. File/image
     * downloads are GETs and already excluded by method.
     */
    static boolean isApplicable(HttpServletRequest request) {
        if (!MUTATING_METHODS.contains(request.getMethod())) return false;
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank()) return false;
        String path = effectivePath(request);
        if (!path.startsWith("/api/")) return false;
        if (path.startsWith("/api/auth/")) return false;
        if (path.startsWith("/api/admin/backups")) return false;
        if (path.startsWith("/api/admin/registration-codes")) return false;
        if (path.matches("/api/admin/users/[^/]+/credentials")) return false;
        if (path.endsWith("/download")) return false;
        String accept = request.getHeader("Accept");
        return accept == null || !accept.contains("text/event-stream");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String username = authentication == null ? null : authentication.getName();
        if (username == null || username.isBlank() || "anonymousUser".equals(username)) {
            // Authorization has already run; an anonymous principal here
            // means the endpoint does not require a user, and there is
            // nobody to scope the key to. Execute normally.
            chain.doFilter(request, response);
            return;
        }

        String key = request.getHeader(HEADER).trim();
        if (!isValidKey(key)) {
            writeError(response, 400, "IDEMPOTENCY_KEY_INVALID",
                    "مفتاح عدم التكرار غير صالح. استخدم مفتاحًا فريدًا لكل عملية.");
            return;
        }
        String method = request.getMethod();
        String path = effectivePath(request);
        if (path.length() > MAX_PATH_LENGTH) {
            chain.doFilter(request, response);
            return;
        }

        byte[] body = readBody(request, properties.maxRequestBodyBytes());
        if (body == null) {
            writeError(response, 413, "REQUEST_TOO_LARGE",
                    "حجم الطلب أكبر من الحد المسموح.");
            return;
        }
        List<MultipartBodyParser.ParsedPart> parts = null;
        if (MultipartBodyParser.isMultipart(request.getContentType())) {
            parts = MultipartBodyParser.parse(body,
                    MultipartBodyParser.boundaryOf(request.getContentType()));
        }
        String requestHash = hash(request, body, parts);
        CachedBodyHttpServletRequest cached =
                new CachedBodyHttpServletRequest(request, body, parts);

        long deadline = System.nanoTime() + properties.waitTimeout().toNanos();
        int reserveAttempts = 0;
        while (true) {
            IdempotencyStore.Reservation reservation;
            try {
                reservation = store.tryReserve(username, method, path, key, requestHash);
            } catch (IdempotencyStore.StoreUnavailableException unavailable) {
                log.error("Idempotency store unavailable; executing {} {} without "
                        + "idempotency protection", method, path, unavailable.getCause());
                chain.doFilter(cached, response);
                return;
            }
            if (reservation.reserved()) {
                executeAndStore(reservation.entry().id(), cached, response, chain);
                return;
            }
            IdempotencyStore.Entry existing = reservation.entry();
            if (existing == null) {
                // The competing row was released before it could be read
                // (or the insert failed for a non-duplicate reason).
                if (++reserveAttempts >= 3) {
                    log.error("Could not reserve idempotency key for {} {}; executing "
                            + "without idempotency protection", method, path);
                    chain.doFilter(cached, response);
                    return;
                }
                continue;
            }
            if (!existing.requestHash().equals(requestHash)) {
                writeError(response, 409, "IDEMPOTENCY_KEY_REUSED",
                        "تم استخدام مفتاح عدم التكرار هذا من قبل مع بيانات مختلفة. "
                                + "استخدم مفتاحًا جديدًا لهذه العملية.");
                return;
            }
            if (existing.completed()) {
                replay(existing, response);
                return;
            }
            // Same key and hash, still executing: wait for it, take over
            // an abandoned reservation, or ask the client to retry.
            if (existing.createdAt().isBefore(
                    Instant.now().minus(properties.inProgressTimeout()))) {
                try {
                    if (store.deleteStaleReservation(existing.id(),
                            Instant.now().minus(properties.inProgressTimeout()))) {
                        log.warn("Took over abandoned idempotency reservation {} for {} {}",
                                existing.id(), method, path);
                        continue;
                    }
                } catch (IdempotencyStore.StoreUnavailableException unavailable) {
                    log.error("Idempotency store unavailable while clearing a stale "
                            + "reservation for {} {}", method, path, unavailable.getCause());
                }
            }
            if (System.nanoTime() >= deadline) {
                response.setHeader("Retry-After", "2");
                writeError(response, 409, "IDEMPOTENCY_IN_PROGRESS",
                        "نفس العملية ما زالت قيد التنفيذ. انتظر قليلًا ثم أعد المحاولة "
                                + "بنفس المفتاح.");
                return;
            }
            if (!sleep(properties.pollInterval().toMillis())) {
                response.setHeader("Retry-After", "2");
                writeError(response, 409, "IDEMPOTENCY_IN_PROGRESS",
                        "نفس العملية ما زالت قيد التنفيذ. انتظر قليلًا ثم أعد المحاولة "
                                + "بنفس المفتاح.");
                return;
            }
            // Loop: tryReserve now either finds the completed row, finds
            // it still in progress, or reserves it if it was released.
        }
    }

    private void executeAndStore(long reservationId, HttpServletRequest request,
                                 HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ContentCachingResponseWrapper capturing = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(request, capturing);
        } catch (ServletException | IOException | RuntimeException failure) {
            releaseQuietly(reservationId);
            throw failure;
        }
        int status = capturing.getStatus();
        byte[] responseBody = capturing.getContentAsByteArray();
        if (isStorable(status, capturing, responseBody)) {
            try {
                store.complete(reservationId, status,
                        new String(responseBody, StandardCharsets.UTF_8));
            } catch (IdempotencyStore.StoreUnavailableException unavailable) {
                // The operation already executed; still send its real
                // response. A retry may re-execute, which is logged.
                log.error("Could not store idempotent response for reservation {}; "
                        + "a retry with the same key may execute again",
                        reservationId, unavailable.getCause());
                releaseQuietly(reservationId);
            }
        } else {
            releaseQuietly(reservationId);
        }
        capturing.copyBodyToResponse();
    }

    private boolean isStorable(int status, ContentCachingResponseWrapper response, byte[] body) {
        boolean storableStatus = (status >= 200 && status < 300)
                || (status >= 400 && status < 500 && !NON_STORABLE_STATUSES.contains(status));
        if (!storableStatus) return false;
        if (body.length > MAX_STORED_BODY_BYTES) {
            log.warn("Idempotent response of {} bytes exceeds the stored-body limit; "
                    + "it will not be replayable", body.length);
            return false;
        }
        // A Set-Cookie header does not block storage: only the status
        // and body are stored, headers are never stored or replayed
        // (see replay()), so cookie material cannot leak to a
        // duplicate. Rejecting such responses instead would release
        // the reservation and let every duplicate re-execute, because
        // the CSRF cookie rides on ordinary responses. Endpoints whose
        // body itself is secret (auth, registration codes, credential
        // changes) are excluded in isApplicable(). Only JSON (or
        // empty) bodies are replayed: the schema has no column for the
        // original content type.
        if (body.length == 0) return true;
        String contentType = response.getContentType();
        if (contentType == null) return false;
        String base = contentType.split(";", 2)[0].trim().toLowerCase();
        return base.equals("application/json") || base.endsWith("+json");
    }

    private void replay(IdempotencyStore.Entry existing, HttpServletResponse response)
            throws IOException {
        byte[] body = existing.responseBody() == null
                ? new byte[0]
                : existing.responseBody().getBytes(StandardCharsets.UTF_8);
        response.setStatus(existing.responseStatus());
        response.setHeader(REPLAYED_HEADER, "true");
        response.setHeader("Cache-Control", "no-store");
        if (body.length > 0) {
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentLength(body.length);
            response.getOutputStream().write(body);
        }
    }

    private void releaseQuietly(long reservationId) {
        try {
            store.release(reservationId);
        } catch (IdempotencyStore.StoreUnavailableException unavailable) {
            log.error("Could not release idempotency reservation {}; it will expire "
                    + "with the retention cleanup", reservationId, unavailable.getCause());
        }
    }

    /**
     * Servlet path, falling back to the request URI (minus context
     * path) when the container leaves the servlet path empty, as
     * MockMvc does.
     */
    static String effectivePath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (servletPath != null && !servletPath.isEmpty()) return servletPath;
        String uri = request.getRequestURI() == null ? "" : request.getRequestURI();
        String contextPath = request.getContextPath() == null ? "" : request.getContextPath();
        return uri.startsWith(contextPath) ? uri.substring(contextPath.length()) : uri;
    }

    private static boolean isValidKey(String key) {
        if (key.isEmpty() || key.length() > MAX_KEY_LENGTH) return false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c <= ' ' || c > '~') return false; // printable ASCII, no spaces
        }
        return true;
    }

    /** Reads the whole body, or returns null when it exceeds the limit. */
    private static byte[] readBody(HttpServletRequest request, int maxBytes) throws IOException {
        try (InputStream input = request.getInputStream()) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) >= 0) {
                if (buffer.size() + read > maxBytes) return null;
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }

    /**
     * SHA-256 over method, path, query string, base content type and
     * body. Multipart bodies contribute their parsed parts (name,
     * filename, content type, bytes) instead of the raw bytes, because
     * the boundary differs on every retry.
     */
    static String hash(HttpServletRequest request, byte[] body,
                       List<MultipartBodyParser.ParsedPart> parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, request.getMethod());
            update(digest, effectivePath(request));
            update(digest, request.getQueryString() == null ? "" : request.getQueryString());
            String contentType = request.getContentType();
            update(digest, contentType == null ? ""
                    : contentType.split(";", 2)[0].trim().toLowerCase());
            if (parts != null) {
                for (MultipartBodyParser.ParsedPart part : parts) {
                    update(digest, part.name() == null ? "" : part.name());
                    update(digest, part.submittedFileName() == null ? "" : part.submittedFileName());
                    update(digest, part.contentType() == null ? "" : part.contentType());
                    digest.update(part.body());
                    digest.update((byte) 0);
                }
            } else {
                digest.update(body);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void update(MessageDigest digest, String value) {
        digest.update(value.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }

    private static boolean sleep(long millis) {
        try {
            Thread.sleep(Math.max(1, millis));
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Same JSON shape as SecurityExceptionHandler, plus a stable code. */
    private static void writeError(HttpServletResponse response, int status,
                                   String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":" + status
                + ",\"code\":\"" + code + "\""
                + ",\"message\":\"" + message + "\"}");
    }
}
