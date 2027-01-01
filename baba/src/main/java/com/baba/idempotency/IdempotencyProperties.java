package com.baba.idempotency;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Tunables for {@link IdempotencyFilter}. All have safe defaults, so no
 * configuration is required; they exist so operations can adjust the
 * behaviour without a code change.
 */
@Component
public class IdempotencyProperties {

    /** How long a duplicate waits for the first request to finish. */
    private final Duration waitTimeout;
    /** Poll interval while waiting for the first request. */
    private final Duration pollInterval;
    /**
     * An in-progress reservation older than this is treated as abandoned
     * (executor crashed) and a retry may take the key over.
     */
    private final Duration inProgressTimeout;
    /**
     * Largest request body buffered for hashing. Bigger requests execute
     * without idempotency protection instead of being held in memory.
     * The default leaves room for a 10 MB receipt image plus overhead.
     */
    private final int maxRequestBodyBytes;
    /** Stored responses are kept this long, then deleted. */
    private final Duration retention;

    public IdempotencyProperties(
            @Value("${app.idempotency.wait-timeout:PT3S}") Duration waitTimeout,
            @Value("${app.idempotency.poll-interval:PT0.1S}") Duration pollInterval,
            @Value("${app.idempotency.in-progress-timeout:PT5M}") Duration inProgressTimeout,
            @Value("${app.idempotency.max-request-body-bytes:16777216}") int maxRequestBodyBytes,
            @Value("${app.idempotency.retention:P7D}") Duration retention) {
        this.waitTimeout = waitTimeout;
        this.pollInterval = pollInterval;
        this.inProgressTimeout = inProgressTimeout;
        this.maxRequestBodyBytes = maxRequestBodyBytes;
        this.retention = retention;
    }

    public Duration waitTimeout() { return waitTimeout; }
    public Duration pollInterval() { return pollInterval; }
    public Duration inProgressTimeout() { return inProgressTimeout; }
    public int maxRequestBodyBytes() { return maxRequestBodyBytes; }
    public Duration retention() { return retention; }
}
