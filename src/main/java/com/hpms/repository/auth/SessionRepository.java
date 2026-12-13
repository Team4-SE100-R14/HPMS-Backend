package com.hpms.repository.auth;

import com.hpms.entity.auth.Session;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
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

    /** Returns when the workstation of a session was locked; empty when it is not locked. */
    @Query("SELECT s.workstationLockedAt FROM Session s WHERE s.id = :id")
    Optional<Instant> findWorkstationLockedAtById(@Param("id") String id);

    /** Looks a session up by id with a pessimistic write lock for atomic lock, unlock and rotation. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Session s WHERE s.id = :id")
    Optional<Session> findByIdForUpdate(@Param("id") String id);

    List<Session> findByFamilyId(String familyId);

    /** Sessions of the user that have not been revoked and whose refresh token has not yet expired. */
    List<Session> findByUser_UserIdAndRevokeAtIsNullAndExpiredAtAfter(String userId, Instant now);
}
