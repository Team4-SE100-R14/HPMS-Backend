package com.hpms.entity.consultation;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Outpatient clinical examination encounter.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "clinical_encounter")
public class ClinicalEncounter {

    @Id
    @Column(name = "encounter_id", length = 50)
    private String encounterId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "record_id", nullable = false)
    private HealthRecord healthRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id", nullable = false)
    private MedicalStaff doctor;

    @Builder.Default
    @Column(name = "exam_date_time", nullable = false)
    private Instant examDateTime = Instant.now();

    @Column(name = "chief_complaint", nullable = false, columnDefinition = "TEXT")
    private String chiefComplaint;

    @Column(name = "clinical_symptoms", columnDefinition = "TEXT")
    private String clinicalSymptoms;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "preliminary_icd10_code")
    private Icd10Diagnosis preliminaryDiagnosis;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "final_icd10_code")
    private Icd10Diagnosis finalDiagnosis;

    @Column(name = "treatment_conclusion", columnDefinition = "TEXT")
    private String treatmentConclusion;

    @Column(name = "acuity_category", length = 20)
    private String acuityCategory;

    @Column(name = "priority_level")
    private Integer priorityLevel;

    @Column(name = "queue_number")
    private Integer queueNumber;

    @Builder.Default
    @Column(name = "status", nullable = false, length = 30)
    private String status = "WAITING";

    @Builder.Default
    @Column(name = "is_locked", nullable = false)
    private Boolean isLocked = false;

    @Column(name = "closure_note")
    private String closureNote;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "completion_time")
    private Instant completionTime;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "locked_by")
    private MedicalStaff lockedBy;
}
