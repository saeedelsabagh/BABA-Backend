package com.baba.repository;

import com.baba.entity.IdempotencyKey;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    Optional<IdempotencyKey> findByUsernameAndMethodAndPathAndIdempotencyKey(
            String username, String method, String path, String idempotencyKey);

    /** Completes a reservation; only the still-in-progress row matches. */
    @Modifying
    @Query("update IdempotencyKey entry set entry.responseStatus = :status, "
            + "entry.responseBody = :body "
            + "where entry.id = :id and entry.responseStatus is null")
    int complete(@Param("id") Long id, @Param("status") int status, @Param("body") String body);

    /**
     * Releases a reservation without storing a response (5xx, a
     * non-storable response, or an execution failure), so a retry with
     * the same key executes again. A completed row is never deleted here.
     */
    @Modifying
    @Query("delete from IdempotencyKey entry "
            + "where entry.id = :id and entry.responseStatus is null")
    int release(@Param("id") Long id);

    /**
     * Deletes an in-progress reservation that is older than the cutoff
     * (its executor is presumed dead, e.g. the process crashed
     * mid-request), allowing a retry to take the key over.
     */
    @Modifying
    @Query("delete from IdempotencyKey entry "
            + "where entry.id = :id and entry.responseStatus is null "
            + "and entry.createdAt < :cutoff")
    int deleteStaleReservation(@Param("id") Long id, @Param("cutoff") Instant cutoff);

    @Modifying
    @Query("delete from IdempotencyKey entry where entry.createdAt < :cutoff")
    int deleteCreatedBefore(@Param("cutoff") Instant cutoff);
}
