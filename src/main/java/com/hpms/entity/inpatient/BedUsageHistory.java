package com.hpms.entity.inpatient;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Bed occupancy allocation and transfer record.
 */
@Entity
@Table(name = "bed_usage_history")
public class BedUsageHistory {

    @Id
    @Column(name = "history_id", length = 50)
    private String historyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inpatient_id", nullable = false)
    private InpatientRecord inpatientRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bed_id", nullable = false)
    private Bed bed;

    @Column(name = "start_time", nullable = false)
    private Instant startTime = Instant.now();

    @Column(name = "end_time")
    private Instant endTime;

    @Column(name = "release_reason", length = 50)
    private String releaseReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public BedUsageHistory() {
    }

    public String getHistoryId() {
        return this.historyId;
    }

    public void setHistoryId(String historyId) {
        this.historyId = historyId;
    }

    public InpatientRecord getInpatientRecord() {
        return this.inpatientRecord;
    }

    public void setInpatientRecord(InpatientRecord inpatientRecord) {
        this.inpatientRecord = inpatientRecord;
    }

    public Bed getBed() {
        return this.bed;
    }

    public void setBed(Bed bed) {
        this.bed = bed;
    }

    public Instant getStartTime() {
        return this.startTime;
    }

    public void setStartTime(Instant startTime) {
        this.startTime = startTime;
    }

    public Instant getEndTime() {
        return this.endTime;
    }

    public void setEndTime(Instant endTime) {
        this.endTime = endTime;
    }

    public String getReleaseReason() {
        return this.releaseReason;
    }

    public void setReleaseReason(String releaseReason) {
        this.releaseReason = releaseReason;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
