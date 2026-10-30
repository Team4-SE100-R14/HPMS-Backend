package com.hpms.entity.inpatient;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Bed occupancy allocation and transfer record.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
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

    @Builder.Default
    @Column(name = "start_time", nullable = false)
    private Instant startTime = Instant.now();

    @Column(name = "end_time")
    private Instant endTime;

    @Column(name = "release_reason", length = 50)
    private String releaseReason;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
