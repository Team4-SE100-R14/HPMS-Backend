package com.hpms.entity.inpatient;

import com.hpms.entity.catalog.Department;
import com.hpms.entity.catalog.Icd10Diagnosis;
import com.hpms.entity.healthrecord.HealthRecord;
import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Inpatient admission and hospitalization medical record.
 */
@Entity
@Table(name = "inpatient_record")
public class InpatientRecord {

    @Id
    @Column(name = "inpatient_id", length = 50)
    private String inpatientId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "record_id", nullable = false)
    private HealthRecord healthRecord;

    @Column(name = "admission_date_time", nullable = false)
    private Instant admissionDateTime = Instant.now();

    @Column(name = "discharge_date_time")
    private Instant dischargeDateTime;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "admitting_department_code", nullable = false)
    private Department admittingDepartment;

    @Column(name = "admission_diagnosis", nullable = false)
    private String admissionDiagnosis;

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

    @Column(name = "follow_up_instructions", columnDefinition = "TEXT")
    private String followUpInstructions;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "icd10_code")
    private Icd10Diagnosis icd10Diagnosis;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public InpatientRecord() {
    }

    public String getInpatientId() {
        return this.inpatientId;
    }

    public void setInpatientId(String inpatientId) {
        this.inpatientId = inpatientId;
    }

    public HealthRecord getHealthRecord() {
        return this.healthRecord;
    }

    public void setHealthRecord(HealthRecord healthRecord) {
        this.healthRecord = healthRecord;
    }

    public Instant getAdmissionDateTime() {
        return this.admissionDateTime;
    }

    public void setAdmissionDateTime(Instant admissionDateTime) {
        this.admissionDateTime = admissionDateTime;
    }

    public Instant getDischargeDateTime() {
        return this.dischargeDateTime;
    }

    public void setDischargeDateTime(Instant dischargeDateTime) {
        this.dischargeDateTime = dischargeDateTime;
    }

    public Department getAdmittingDepartment() {
        return this.admittingDepartment;
    }

    public void setAdmittingDepartment(Department admittingDepartment) {
        this.admittingDepartment = admittingDepartment;
    }

    public String getAdmissionDiagnosis() {
        return this.admissionDiagnosis;
    }

    public void setAdmissionDiagnosis(String admissionDiagnosis) {
        this.admissionDiagnosis = admissionDiagnosis;
    }

    public String getStatus() {
        return this.status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public MedicalStaff getAttendingDoctor() {
        return this.attendingDoctor;
    }

    public void setAttendingDoctor(MedicalStaff attendingDoctor) {
        this.attendingDoctor = attendingDoctor;
    }

    public Bed getCurrentBed() {
        return this.currentBed;
    }

    public void setCurrentBed(Bed currentBed) {
        this.currentBed = currentBed;
    }

    public String getDischargeConclusion() {
        return this.dischargeConclusion;
    }

    public void setDischargeConclusion(String dischargeConclusion) {
        this.dischargeConclusion = dischargeConclusion;
    }

    public String getFollowUpInstructions() {
        return this.followUpInstructions;
    }

    public void setFollowUpInstructions(String followUpInstructions) {
        this.followUpInstructions = followUpInstructions;
    }

    public Instant getLockedAt() {
        return this.lockedAt;
    }

    public void setLockedAt(Instant lockedAt) {
        this.lockedAt = lockedAt;
    }

    public Icd10Diagnosis getIcd10Diagnosis() {
        return this.icd10Diagnosis;
    }

    public void setIcd10Diagnosis(Icd10Diagnosis icd10Diagnosis) {
        this.icd10Diagnosis = icd10Diagnosis;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return this.updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

}
