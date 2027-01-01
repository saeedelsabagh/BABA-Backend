package com.baba.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * One row per (username, method, path, idempotency key) for a mutating
 * API request that carried an {@code Idempotency-Key} header.
 *
 * <p>The row is first inserted as a reservation ({@code responseStatus}
 * is null) in its own short transaction before the request executes, so
 * the unique constraint makes exactly one of two concurrent duplicates
 * the executor. When execution finishes with a storable response the row
 * is completed with the status and body, and later duplicates replay
 * that response instead of executing again. Rows are deleted after
 * seven days (see {@code IdempotencyCleanup}).
 *
 * <p>Column lengths keep the unique index within MySQL's 3072-byte
 * InnoDB limit under utf8mb4: (254 + 10 + 320 + 128) * 4 = 2848 bytes.
 */
@Entity
@Table(name = "idempotency_keys",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_idempotency_user_method_path_key",
                columnNames = {"username", "method", "path", "idempotency_key"}),
        indexes = @Index(name = "idx_idempotency_created_at", columnList = "created_at"))
public class IdempotencyKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    /** Authenticated principal name (the user's email in this app). */
    @Column(nullable = false, length = 254)
    private String username;

    @Column(nullable = false, length = 10)
    private String method;

    /** Servlet path only (no query string; the query feeds the hash). */
    @Column(nullable = false, length = 320)
    private String path;

    /** Hex SHA-256 of method, path, query string and request body. */
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    /** Null while the first request is still executing (reserved). */
    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_body", columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected IdempotencyKey() {
    }

    public IdempotencyKey(String idempotencyKey, String username, String method,
                          String path, String requestHash) {
        this.idempotencyKey = idempotencyKey;
        this.username = username;
        this.method = method;
        this.path = path;
        this.requestHash = requestHash;
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getUsername() { return username; }
    public String getMethod() { return method; }
    public String getPath() { return path; }
    public String getRequestHash() { return requestHash; }
    public Integer getResponseStatus() { return responseStatus; }
    public String getResponseBody() { return responseBody; }
    public Instant getCreatedAt() { return createdAt; }
}
