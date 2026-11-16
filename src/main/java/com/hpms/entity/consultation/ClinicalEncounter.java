package com.hpms.entity.consultation;

import lombok.*;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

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

    /** Empty until a doctor calls the patient in; the reception creates the visit before any doctor is involved. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id")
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

    /** Order of the visit inside its department on {@link #queueDate}; handed out by the {@code queue_counter} table. */
    @Column(name = "queue_number")
    private Integer queueNumber;

    /** The queue (department) the visit waits in: the emergency or the outpatient department. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_code")
    private Department department;

    /** The hospital's calendar day of the reception; numbering starts again from 1 every day. */
    @Column(name = "queue_date")
    private LocalDate queueDate;

    /** The visit entered through Code Red; stays true after the patient's identity is completed. */
    @Builder.Default
    @Column(name = "is_code_red", nullable = false)
    private Boolean isCodeRed = false;

    /** When the front desk was reminded that the identity of this Code Red patient is about to be due; once only. */
    @Column(name = "identity_reminded_at")
    private Instant identityRemindedAt;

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
