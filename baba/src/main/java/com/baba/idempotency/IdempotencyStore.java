package com.baba.idempotency;

import com.baba.entity.IdempotencyKey;
import com.baba.repository.IdempotencyKeyRepository;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Persistence for idempotency reservations.
 *
 * <p>Every operation runs in its own short {@code REQUIRES_NEW}
 * transaction, independent of the business transaction of the request
 * being protected: the reservation must be committed (and visible to a
 * concurrent duplicate) before execution starts, and completing or
 * releasing it must not roll back with, or be rolled back by, the
 * business work.
 */
@Service
public class IdempotencyStore {

    /** Snapshot of a stored row; {@code responseStatus} null = in progress. */
    public record Entry(long id, String requestHash, Integer responseStatus,
                        String responseBody, Instant createdAt) {
        public boolean completed() { return responseStatus != null; }
    }

    /**
     * Outcome of {@link #tryReserve}: either this caller reserved the key
     * and must execute, or an entry already existed ({@code entry} may be
     * null if that entry was released again before it could be read, in
     * which case the caller should simply retry reserving).
     */
    public record Reservation(boolean reserved, Entry entry) {
    }

    /** The store itself failed (e.g. table missing); caller degrades gracefully. */
    public static class StoreUnavailableException extends RuntimeException {
        public StoreUnavailableException(Throwable cause) { super(cause); }
    }

    private final IdempotencyKeyRepository repository;
    private final TransactionTemplate transactions;

    public IdempotencyStore(IdempotencyKeyRepository repository,
                            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Inserts the reservation row. The unique constraint on
     * (username, method, path, key) is the concurrency guard: of two
     * simultaneous duplicates exactly one insert succeeds.
     */
    public Reservation tryReserve(String username, String method, String path,
                                  String key, String requestHash) {
        try {
            Entry entry = transactions.execute(status -> toEntry(repository.saveAndFlush(
                    new IdempotencyKey(key, username, method, path, requestHash))));
            return new Reservation(true, entry);
        } catch (DataIntegrityViolationException duplicate) {
            Entry existing = find(username, method, path, key);
            if (existing == null) {
                // Not the unique constraint (or the row vanished again):
                // surface as store failure unless it was just released,
                // which the caller cannot distinguish here, so let the
                // caller retry reserving once via a null entry.
                return new Reservation(false, null);
            }
            return new Reservation(false, existing);
        } catch (RuntimeException failure) {
            throw new StoreUnavailableException(failure);
        }
    }

    public Entry find(String username, String method, String path, String key) {
        try {
            return transactions.execute(status -> repository
                    .findByUsernameAndMethodAndPathAndIdempotencyKey(username, method, path, key)
                    .map(IdempotencyStore::toEntry)
                    .orElse(null));
        } catch (RuntimeException failure) {
            throw new StoreUnavailableException(failure);
        }
    }

    /** Stores the final response on the reservation. */
    public void complete(long id, int status, String body) {
        try {
            transactions.executeWithoutResult(tx -> repository.complete(id, status, body));
        } catch (RuntimeException failure) {
            throw new StoreUnavailableException(failure);
        }
    }

    /** Drops the reservation so a retry may execute again. */
    public void release(long id) {
        try {
            transactions.executeWithoutResult(tx -> repository.release(id));
        } catch (RuntimeException failure) {
            throw new StoreUnavailableException(failure);
        }
    }

    /** Deletes an abandoned in-progress reservation; true if removed. */
    public boolean deleteStaleReservation(long id, Instant cutoff) {
        try {
            Integer removed = transactions.execute(
                    tx -> repository.deleteStaleReservation(id, cutoff));
            return removed != null && removed > 0;
        } catch (RuntimeException failure) {
            throw new StoreUnavailableException(failure);
        }
    }

    /** Deletes every entry created before the cutoff; returns the count. */
    public int deleteCreatedBefore(Instant cutoff) {
        try {
            Integer removed = transactions.execute(tx -> repository.deleteCreatedBefore(cutoff));
            return removed == null ? 0 : removed;
        } catch (RuntimeException failure) {
            throw new StoreUnavailableException(failure);
        }
    }

    private static Entry toEntry(IdempotencyKey row) {
        return new Entry(row.getId(), row.getRequestHash(), row.getResponseStatus(),
                row.getResponseBody(), row.getCreatedAt());
    }
}
