package com.hpms.repository.auth;

import com.hpms.entity.auth.CodeSequence;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CodeSequenceRepository extends JpaRepository<CodeSequence, String> {

    /**
     * Adds one to the counter in a single statement. Concurrent callers queue on the row lock and each
     * increments the latest value; the lock is kept until the caller's transaction ends.
     * (A plain {@code SELECT ... FOR UPDATE} followed by an update is not enough: some databases hand
     * back the value from before the wait.)
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CodeSequence s set s.lastValue = s.lastValue + 1 where s.sequenceKey = :key")
    int increment(@Param("key") String key);

    /**
     * Creates the counter at zero unless it already exists; never changes an existing one. (Saving a new
     * {@code CodeSequence} through JPA would be a merge that overwrites a live counter with zero.)
     * Two callers can still both pass the check, in which case the second one fails on the primary key.
     */
    @Modifying
    @Query(value = "INSERT INTO code_sequence (sequence_key, last_value) "
            + "SELECT CAST(:key AS VARCHAR(20)), 0 "
            + "WHERE NOT EXISTS (SELECT 1 FROM code_sequence WHERE sequence_key = :key)", nativeQuery = true)
    int createIfAbsent(@Param("key") String key);

    /** The counter as seen by the current transaction; call it right after {@link #increment}. */
    @Query("select s.lastValue from CodeSequence s where s.sequenceKey = :key")
    int currentValue(@Param("key") String key);
}
