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
}
