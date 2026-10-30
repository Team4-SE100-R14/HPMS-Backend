package com.hpms.entity.inpatient;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Daily shift progress note for hospitalized patients.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "inpatient_progress_note")
public class InpatientProgressNote {

    @Id
    @Column(name = "note_id", length = 50)
    private String noteId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inpatient_id", nullable = false)
    private InpatientRecord inpatientRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id", nullable = false)
    private MedicalStaff doctor;

    @Builder.Default
    @Column(name = "note_date_time", nullable = false)
    private Instant noteDateTime = Instant.now();

    @Column(name = "clinical_narrative", nullable = false, columnDefinition = "TEXT")
    private String clinicalNarrative;

    @Column(name = "care_instructions", columnDefinition = "TEXT")
    private String careInstructions;

    @Builder.Default
    @Column(name = "is_locked", nullable = false)
    private Boolean isLocked = false;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
