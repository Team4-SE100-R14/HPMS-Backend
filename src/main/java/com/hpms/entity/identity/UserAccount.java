package com.hpms.entity.identity;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * System user authentication and credential profile.
 */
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

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "mfa_enabled", nullable = false)
    private Boolean mfaEnabled = true;

    @Column(name = "mfa_enrolled", nullable = false)
    private Boolean mfaEnrolled = false;

    @Column(name = "mfa_secret_encrypted")
    private String mfaSecretEncrypted;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "recovery_code_remaining", nullable = false)
    private Integer recoveryCodeRemaining = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public UserAccount() {
    }

    public String getUserId() {
        return this.userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return this.username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPasswordHash() {
        return this.passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getRole() {
        return this.role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Boolean getIsActive() {
        return this.isActive;
    }

    public void setIsActive(Boolean isActive) {
        this.isActive = isActive;
    }

    public Boolean getMfaEnabled() {
        return this.mfaEnabled;
    }

    public void setMfaEnabled(Boolean mfaEnabled) {
        this.mfaEnabled = mfaEnabled;
    }

    public Boolean getMfaEnrolled() {
        return this.mfaEnrolled;
    }

    public void setMfaEnrolled(Boolean mfaEnrolled) {
        this.mfaEnrolled = mfaEnrolled;
    }

    public String getMfaSecretEncrypted() {
        return this.mfaSecretEncrypted;
    }

    public void setMfaSecretEncrypted(String mfaSecretEncrypted) {
        this.mfaSecretEncrypted = mfaSecretEncrypted;
    }

    public Instant getLastLoginAt() {
        return this.lastLoginAt;
    }

    public void setLastLoginAt(Instant lastLoginAt) {
        this.lastLoginAt = lastLoginAt;
    }

    public Integer getRecoveryCodeRemaining() {
        return this.recoveryCodeRemaining;
    }

    public void setRecoveryCodeRemaining(Integer recoveryCodeRemaining) {
        this.recoveryCodeRemaining = recoveryCodeRemaining;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
