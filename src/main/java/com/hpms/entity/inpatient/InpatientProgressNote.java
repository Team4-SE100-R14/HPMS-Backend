package com.hpms.entity.inpatient;

import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * One entry of the daily course of an inpatient record. A note is only added: the database refuses to change or
 * delete it, and refuses a note for a record that is not under treatment.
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

    @Column(name = "assessment", length = 2000)
    private String assessment;

    @Column(name = "examination_findings", length = 2000)
    private String examinationFindings;

    /** The adjustments of the treatment the doctor made on this round. */
    @Column(name = "care_instructions", columnDefinition = "TEXT")
    private String careInstructions;

    @Column(name = "idempotency_key", length = 64)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", length = 64)
    private String requestFingerprint;

    @Builder.Default
    @Column(name = "is_locked", nullable = false)
    private Boolean isLocked = false;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
