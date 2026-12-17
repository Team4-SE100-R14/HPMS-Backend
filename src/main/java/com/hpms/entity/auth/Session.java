package com.hpms.entity.auth;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Active user authentication token session.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "session")
public class Session {

    @Id
    @Column(name = "id", length = 50)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private UserAccount user;

    @Column(name = "refresh_token", nullable = false, length = 500)
    private String refreshToken;

    @Column(name = "access_token", columnDefinition = "TEXT")
    private String accessToken;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "expired_at", nullable = false)
    private Instant expiredAt;

    @Column(name = "revoke_at")
    private Instant revokeAt;

    /** Token family shared by every session rotated from one login; {@code null} means the id is the family. */
    @Column(name = "family_id", length = 50)
    private String familyId;

    /** Set when a refresh replaced this session; presenting a rotated session again signals token reuse. */
    @Column(name = "rotated_at")
    private Instant rotatedAt;

    /** Set while the workstation screen of this session is locked; {@code null} means unlocked. */
    @Column(name = "workstation_locked_at")
    private Instant workstationLockedAt;

    /** Wrong unlock passwords entered since the workstation was locked. */
    @Builder.Default
    @Column(name = "unlock_failed_attempts", nullable = false)
    private int unlockFailedAttempts = 0;

    /** Raised by every write; a write based on an older version is refused (optimistic lock). */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Tells whether the workstation screen of this session is locked. */
    public boolean isWorkstationLocked() {
        return workstationLockedAt != null;
    }

    /** Returns the token family of this session; a session without one is its own family. */
    public String familyIdOrOwnId() {
        return familyId != null ? familyId : id;
    }
}
