package com.baba.idempotency;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes idempotency keys older than the retention period (7 days by
 * default, {@code app.idempotency.retention}).
 *
 * <p>Scheduling is enabled on {@code BabaApplication}. The backup
 * module's scheduled beans stay conditional on backups being enabled,
 * so enabling scheduling globally does not activate them. The
 * {@code created_at} index keeps the delete cheap, and a failure (for
 * example the table not existing yet) is logged, never fatal.
 */
@Component
public class IdempotencyCleanup {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanup.class);

    private final IdempotencyStore store;
    private final IdempotencyProperties properties;

    public IdempotencyCleanup(IdempotencyStore store, IdempotencyProperties properties) {
        this.store = store;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.idempotency.cleanup-interval:PT6H}",
            initialDelayString = "${app.idempotency.cleanup-initial-delay:PT5M}")
    void deleteExpiredKeys() {
        try {
            int removed = store.deleteCreatedBefore(Instant.now().minus(properties.retention()));
            if (removed > 0) {
                log.info("Deleted {} expired idempotency keys", removed);
            }
        } catch (IdempotencyStore.StoreUnavailableException unavailable) {
            log.warn("Idempotency cleanup skipped: store unavailable",
                    unavailable.getCause());
        }
    }
}
