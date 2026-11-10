package com.hpms.repository.auth;

import com.hpms.entity.auth.Session;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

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

    List<Session> findByFamilyId(String familyId);

    /** Sessions of the user that have not been revoked and whose refresh token has not yet expired. */
    List<Session> findByUser_UserIdAndRevokeAtIsNullAndExpiredAtAfter(String userId, Instant now);
}
