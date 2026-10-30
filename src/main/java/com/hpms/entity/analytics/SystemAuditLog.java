package com.hpms.entity.analytics;

import com.hpms.entity.identity.UserAccount;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Append-only system security and HIPAA/PHI audit trail.
 */
@Entity
@Table(name = "system_audit_log")
public class SystemAuditLog {

    @Id
    @Column(name = "log_id", length = 50)
    private String logId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private UserAccount actor;

    @Column(name = "action_timestamp", nullable = false)
    private Instant actionTimestamp = Instant.now();

    @Column(name = "action_type", nullable = false, length = 50)
    private String actionType;

    @Column(name = "data_entity", nullable = false, length = 100)
    private String dataEntity;

    @Column(name = "target_id", length = 50)
    private String targetId;

    @Column(name = "outcome", nullable = false, length = 20)
    private String outcome;

    @Column(name = "change_diff", columnDefinition = "jsonb")
    private String changeDiff;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public SystemAuditLog() {
    }

    public String getLogId() {
        return this.logId;
    }

    public void setLogId(String logId) {
        this.logId = logId;
    }

    public UserAccount getActor() {
        return this.actor;
    }

    public void setActor(UserAccount actor) {
        this.actor = actor;
    }

    public Instant getActionTimestamp() {
        return this.actionTimestamp;
    }

    public void setActionTimestamp(Instant actionTimestamp) {
        this.actionTimestamp = actionTimestamp;
    }

    public String getActionType() {
        return this.actionType;
    }

    public void setActionType(String actionType) {
        this.actionType = actionType;
    }

    public String getDataEntity() {
        return this.dataEntity;
    }

    public void setDataEntity(String dataEntity) {
        this.dataEntity = dataEntity;
    }

    public String getTargetId() {
        return this.targetId;
    }

    public void setTargetId(String targetId) {
        this.targetId = targetId;
    }

    public String getOutcome() {
        return this.outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public String getChangeDiff() {
        return this.changeDiff;
    }

    public void setChangeDiff(String changeDiff) {
        this.changeDiff = changeDiff;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
