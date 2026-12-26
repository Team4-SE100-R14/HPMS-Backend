package com.hpms.entity.auth;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * System user authentication and credential profile.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "user_account")
public class UserAccount {

    @Id
    @Column(name = "user_id", length = 50)
    private String userId;

    @Column(name = "username", nullable = false, unique = true, length = 50)
    private String username;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "role", nullable = false, length = 50)
    private String role;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Builder.Default
    @Column(name = "mfa_enabled", nullable = false)
    private Boolean mfaEnabled = true;

    @Builder.Default
    @Column(name = "mfa_enrolled", nullable = false)
    private Boolean mfaEnrolled = false;

    @Column(name = "mfa_secret_encrypted")
    private String mfaSecretEncrypted;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Builder.Default
    @Column(name = "recovery_code_remaining", nullable = false)
    private Integer recoveryCodeRemaining = 0;

    /** True while the user holds a password an administrator chose; everything but changing it is refused. */
    @Builder.Default
    @Column(name = "must_change_password", nullable = false)
    private Boolean mustChangePassword = false;

    @Column(name = "avatar_key", length = 300)
    private String avatarKey;

    @Column(name = "avatar_content_type", length = 50)
    private String avatarContentType;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
