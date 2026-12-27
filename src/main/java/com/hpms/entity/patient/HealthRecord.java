package com.hpms.entity.patient;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Longitudinal patient health booklet header.
 */
@Entity
@Table(name = "health_record")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HealthRecord {

    @Id
    @Column(name = "record_id", length = 50)
    private String recordId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false, unique = true)
    private Patient patient;

    @Builder.Default
    @Column(name = "created_date", nullable = false)
    private LocalDate createdDate = LocalDate.now();

    @Builder.Default
    @Column(name = "status", nullable = false, length = 30)
    private String status = "ACTIVE";

    @Column(name = "lock_reason", length = 500)
    private String lockReason;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "locked_by", length = 50)
    private String lockedBy;

    @Column(name = "blood_type", length = 5)
    private String bloodType;

    @Column(name = "rh_factor", length = 5)
    private String rhFactor;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public boolean isLocked() {
        return "LOCKED".equals(this.status);
    }
}
