package com.hpms.entity.inpatient;

import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Audit history of bed status transitions.
 */
@Entity
@Table(name = "bed_status_history")
public class BedStatusHistory {

    @Id
    @Column(name = "bed_status_history_id", length = 50)
    private String bedStatusHistoryId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bed_id", nullable = false)
    private Bed bed;

    @Column(name = "old_status", length = 30)
    private String oldStatus;

    @Column(name = "new_status", nullable = false, length = 30)
    private String newStatus;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt = Instant.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by_user_id")
    private MedicalStaff changedByUser;

    @Column(name = "reason")
    private String reason;

    public BedStatusHistory() {
    }

    public String getBedStatusHistoryId() {
        return this.bedStatusHistoryId;
    }

    public void setBedStatusHistoryId(String bedStatusHistoryId) {
        this.bedStatusHistoryId = bedStatusHistoryId;
    }

    public Bed getBed() {
        return this.bed;
    }

    public void setBed(Bed bed) {
        this.bed = bed;
    }

    public String getOldStatus() {
        return this.oldStatus;
    }

    public void setOldStatus(String oldStatus) {
        this.oldStatus = oldStatus;
    }

    public String getNewStatus() {
        return this.newStatus;
    }

    public void setNewStatus(String newStatus) {
        this.newStatus = newStatus;
    }

    public Instant getChangedAt() {
        return this.changedAt;
    }

    public void setChangedAt(Instant changedAt) {
        this.changedAt = changedAt;
    }

    public MedicalStaff getChangedByUser() {
        return this.changedByUser;
    }

    public void setChangedByUser(MedicalStaff changedByUser) {
        this.changedByUser = changedByUser;
    }

    public String getReason() {
        return this.reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

}
