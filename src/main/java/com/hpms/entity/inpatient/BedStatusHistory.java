package com.hpms.entity.inpatient;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Audit history of bed status transitions.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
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

    @Builder.Default
    @Column(name = "changed_at", nullable = false)
    private Instant changedAt = Instant.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by_user_id")
    private MedicalStaff changedByUser;

    @Column(name = "reason")
    private String reason;
}
