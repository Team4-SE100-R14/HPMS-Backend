package com.hpms.entity.outpatient;

import com.hpms.entity.catalog.Icd10Diagnosis;
import com.hpms.entity.healthrecord.HealthRecord;
import com.hpms.entity.identity.MedicalStaff;
import com.hpms.entity.identity.Patient;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Outpatient clinical examination encounter.
 */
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

    @Column(name = "status", nullable = false, length = 30)
    private String status = "WAITING";

    @Column(name = "is_locked", nullable = false)
    private Boolean isLocked = false;

    @Column(name = "closure_note")
    private String closureNote;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "completion_time")
    private Instant completionTime;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "locked_by")
    private MedicalStaff lockedBy;

    public ClinicalEncounter() {
    }

    public String getEncounterId() {
        return this.encounterId;
    }

    public void setEncounterId(String encounterId) {
        this.encounterId = encounterId;
    }

    public Patient getPatient() {
        return this.patient;
    }

    public void setPatient(Patient patient) {
        this.patient = patient;
    }

    public HealthRecord getHealthRecord() {
        return this.healthRecord;
    }

    public void setHealthRecord(HealthRecord healthRecord) {
        this.healthRecord = healthRecord;
    }

    public MedicalStaff getDoctor() {
        return this.doctor;
    }

    public void setDoctor(MedicalStaff doctor) {
        this.doctor = doctor;
    }

    public Instant getExamDateTime() {
        return this.examDateTime;
    }

    public void setExamDateTime(Instant examDateTime) {
        this.examDateTime = examDateTime;
    }

    public String getChiefComplaint() {
        return this.chiefComplaint;
    }

    public void setChiefComplaint(String chiefComplaint) {
        this.chiefComplaint = chiefComplaint;
    }

    public String getClinicalSymptoms() {
        return this.clinicalSymptoms;
    }

    public void setClinicalSymptoms(String clinicalSymptoms) {
        this.clinicalSymptoms = clinicalSymptoms;
    }

    public Icd10Diagnosis getPreliminaryDiagnosis() {
        return this.preliminaryDiagnosis;
    }

    public void setPreliminaryDiagnosis(Icd10Diagnosis preliminaryDiagnosis) {
        this.preliminaryDiagnosis = preliminaryDiagnosis;
    }

    public Icd10Diagnosis getFinalDiagnosis() {
        return this.finalDiagnosis;
    }

    public void setFinalDiagnosis(Icd10Diagnosis finalDiagnosis) {
        this.finalDiagnosis = finalDiagnosis;
    }

    public String getTreatmentConclusion() {
        return this.treatmentConclusion;
    }

    public void setTreatmentConclusion(String treatmentConclusion) {
        this.treatmentConclusion = treatmentConclusion;
    }

    public String getAcuityCategory() {
        return this.acuityCategory;
    }

    public void setAcuityCategory(String acuityCategory) {
        this.acuityCategory = acuityCategory;
    }

    public Integer getPriorityLevel() {
        return this.priorityLevel;
    }

    public void setPriorityLevel(Integer priorityLevel) {
        this.priorityLevel = priorityLevel;
    }

    public Integer getQueueNumber() {
        return this.queueNumber;
    }

    public void setQueueNumber(Integer queueNumber) {
        this.queueNumber = queueNumber;
    }

    public String getStatus() {
        return this.status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Boolean getIsLocked() {
        return this.isLocked;
    }

    public void setIsLocked(Boolean isLocked) {
        this.isLocked = isLocked;
    }

    public String getClosureNote() {
        return this.closureNote;
    }

    public void setClosureNote(String closureNote) {
        this.closureNote = closureNote;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getCompletionTime() {
        return this.completionTime;
    }

    public void setCompletionTime(Instant completionTime) {
        this.completionTime = completionTime;
    }

    public Instant getLockedAt() {
        return this.lockedAt;
    }

    public void setLockedAt(Instant lockedAt) {
        this.lockedAt = lockedAt;
    }

    public MedicalStaff getLockedBy() {
        return this.lockedBy;
    }

    public void setLockedBy(MedicalStaff lockedBy) {
        this.lockedBy = lockedBy;
    }

}
