package com.hpms.entity.identity;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * MFA backup recovery code hash.
 */
@Entity
@Table(name = "mfa_recovery_code")
public class MfaRecoveryCode {

    @Id
    @Column(name = "recovery_code_id", length = 50)
    private String recoveryCodeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private UserAccount user;

    @Column(name = "code_hash", nullable = false)
    private String codeHash;

    @Column(name = "is_used", nullable = false)
    private Boolean isUsed = false;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public MfaRecoveryCode() {
    }

    public String getRecoveryCodeId() {
        return this.recoveryCodeId;
    }

    public void setRecoveryCodeId(String recoveryCodeId) {
        this.recoveryCodeId = recoveryCodeId;
    }

    public UserAccount getUser() {
        return this.user;
    }

    public void setUser(UserAccount user) {
        this.user = user;
    }

    public String getCodeHash() {
        return this.codeHash;
    }

    public void setCodeHash(String codeHash) {
        this.codeHash = codeHash;
    }

    public Boolean getIsUsed() {
        return this.isUsed;
    }

    public void setIsUsed(Boolean isUsed) {
        this.isUsed = isUsed;
    }

    public Instant getUsedAt() {
        return this.usedAt;
    }

    public void setUsedAt(Instant usedAt) {
        this.usedAt = usedAt;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
