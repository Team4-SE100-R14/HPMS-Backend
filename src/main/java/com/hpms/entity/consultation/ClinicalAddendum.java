package com.hpms.entity.consultation;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Post-lock addendum appended to a locked clinical encounter.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "clinical_addendum")
public class ClinicalAddendum {

    @Id
    @Column(name = "addendum_id", length = 50)
    private String addendumId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id", nullable = false)
    private ClinicalEncounter encounter;

    @Column(name = "addendum_content", nullable = false, columnDefinition = "TEXT")
    private String addendumContent;

    @Column(name = "reason_for_addendum", nullable = false)
    private String reasonForAddendum;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_doctor_id", nullable = false)
    private MedicalStaff createdByDoctor;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "is_locked", nullable = false)
    private Boolean isLocked = true;
}
