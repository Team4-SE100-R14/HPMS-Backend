package com.hpms.entity.inpatient;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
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

    /** The nurse or doctor who gave the bed. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by")
    private MedicalStaff assignedBy;

    /** Who released the bed, when the stay in it ended. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "released_by")
    private MedicalStaff releasedBy;

    /** Why the patient was moved, when the stay ended with a change of bed. */
    @Column(name = "transfer_reason")
    private String transferReason;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
