package com.hpms.repository.auth;

import com.hpms.entity.auth.Session;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SessionRepository extends JpaRepository<Session, String> {

    /**
     * Looks a session up by the SHA-256 hash of its refresh token, locking the row so two
     * concurrent refreshes with the same token cannot both rotate it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Session> findByRefreshToken(String refreshTokenHash);

    /** Reads a session by refresh token hash without taking a row lock, safe for read-only transactions. */
    @Query("SELECT s FROM Session s WHERE s.refreshToken = :refreshTokenHash")
    Optional<Session> findByRefreshTokenReadOnly(@Param("refreshTokenHash") String refreshTokenHash);

    /**
     * Tells whether the workstation is locked on any live session of the family the given session belongs to: an
     * access token issued before the last refresh still names an older session of that family.
     */
    @Query("SELECT COUNT(locked) > 0 FROM Session s, Session locked "
            + "WHERE s.id = :sessionId AND (locked.id = s.id OR locked.familyId = s.familyId) "
            + "AND locked.workstationLockedAt IS NOT NULL AND locked.revokeAt IS NULL")
    boolean existsLockedWorkstationInFamilyOf(@Param("sessionId") String sessionId);

    /** Ids of the family's live sessions that are still current or were rotated after the given time. */
    @Query("SELECT s.id FROM Session s WHERE (s.familyId = :familyId OR s.id = :familyId) "
            + "AND s.revokeAt IS NULL AND (s.rotatedAt IS NULL OR s.rotatedAt > :rotatedAfter)")
    List<String> findRecentSessionIdsOfFamily(@Param("familyId") String familyId,
                                              @Param("rotatedAfter") Instant rotatedAfter);

    /**
     * Ends the given sessions in one statement and clears their workstation lock, keeping the time of those already
     * ended. Ending a session never fails on a version conflict; it raises the version, so a request that read the
     * session before cannot write it back as live.
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Session s SET s.revokeAt = COALESCE(s.revokeAt, :revokedAt), s.workstationLockedAt = NULL, "
            + "s.unlockFailedAttempts = 0, s.version = s.version + 1 WHERE s.id IN :ids")
    int revokeAll(@Param("ids") Collection<String> ids, @Param("revokedAt") Instant revokedAt);

    List<Session> findByFamilyId(String familyId);

    /** Sessions of the user that have not been revoked and whose refresh token has not yet expired. */
    List<Session> findByUser_UserIdAndRevokeAtIsNullAndExpiredAtAfter(String userId, Instant now);
}
