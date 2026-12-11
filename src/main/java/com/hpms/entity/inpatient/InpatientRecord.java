package com.hpms.entity.inpatient;

import lombok.*;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.HealthRecord;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Inpatient admission and hospitalization medical record.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "inpatient_record")
public class InpatientRecord {

    @Id
    @Column(name = "inpatient_id", length = 50)
    private String inpatientId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "record_id", nullable = false)
    private HealthRecord healthRecord;

    /** When the doctor ordered the admission; the patient waits for a bed from this moment. */
    @Builder.Default
    @Column(name = "indicated_at", nullable = false)
    private Instant indicatedAt = Instant.now();

    /** When the patient was given a bed, so when the stay in hospital began; empty while the patient waits. */
    @Column(name = "admission_date_time")
    private Instant admissionDateTime;

    @Column(name = "discharge_date_time")
    private Instant dischargeDateTime;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "admitting_department_code", nullable = false)
    private Department admittingDepartment;

    @Column(name = "admission_diagnosis", nullable = false, length = 500)
    private String admissionDiagnosis;

    @Builder.Default
    @Column(name = "status", nullable = false, length = 30)
    private String status = "INITIALIZED";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "attending_doctor_id", nullable = false)
    private MedicalStaff attendingDoctor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "current_bed_id")
    private Bed currentBed;

    @Column(name = "discharge_conclusion", columnDefinition = "TEXT")
    private String dischargeConclusion;

    /** The condition of the patient when leaving the hospital. */
    @Column(name = "discharge_condition", columnDefinition = "TEXT")
    private String dischargeCondition;

    @Column(name = "follow_up_instructions", columnDefinition = "TEXT")
    private String followUpInstructions;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "icd10_code")
    private Icd10Diagnosis icd10Diagnosis;

    /** The visit this record was admitted from; empty for a record created before admissions were linked to visits. */
    @Column(name = "source_encounter_id", length = 50, updatable = false)
    private String sourceEncounterId;

    /** The client's key of the admission request, kept with its fingerprint to recognise a repeated request. */
    @Column(name = "idempotency_key", length = 64, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", length = 64, updatable = false)
    private String requestFingerprint;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
