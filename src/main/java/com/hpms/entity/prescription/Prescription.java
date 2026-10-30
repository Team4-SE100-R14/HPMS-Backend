package com.hpms.entity.prescription;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Electronic outpatient/inpatient medication prescription header.
 */
@Entity
@Table(name = "prescription")
public class Prescription {

    @Id
    @Column(name = "prescription_id", length = 50)
    private String prescriptionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id", nullable = false)
    private ClinicalEncounter encounter;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id", nullable = false)
    private MedicalStaff doctor;

    @Column(name = "prescribed_date_time", nullable = false)
    private Instant prescribedDateTime = Instant.now();

    @Column(name = "doctor_instructions", length = 500)
    private String doctorInstructions;

    @Column(name = "status", nullable = false, length = 30)
    private String status = "DRAFT";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_prescription_id")
    private Prescription parentPrescription;

    @Column(name = "replacement_reason", columnDefinition = "TEXT")
    private String replacementReason;

    @Column(name = "prescription_code", length = 50)
    private String prescriptionCode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public Prescription() {
    }

    public String getPrescriptionId() {
        return this.prescriptionId;
    }

    public void setPrescriptionId(String prescriptionId) {
        this.prescriptionId = prescriptionId;
    }

    public ClinicalEncounter getEncounter() {
        return this.encounter;
    }

    public void setEncounter(ClinicalEncounter encounter) {
        this.encounter = encounter;
    }

    public MedicalStaff getDoctor() {
        return this.doctor;
    }

    public void setDoctor(MedicalStaff doctor) {
        this.doctor = doctor;
    }

    public Instant getPrescribedDateTime() {
        return this.prescribedDateTime;
    }

    public void setPrescribedDateTime(Instant prescribedDateTime) {
        this.prescribedDateTime = prescribedDateTime;
    }

    public String getDoctorInstructions() {
        return this.doctorInstructions;
    }

    public void setDoctorInstructions(String doctorInstructions) {
        this.doctorInstructions = doctorInstructions;
    }

    public String getStatus() {
        return this.status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Prescription getParentPrescription() {
        return this.parentPrescription;
    }

    public void setParentPrescription(Prescription parentPrescription) {
        this.parentPrescription = parentPrescription;
    }

    public String getReplacementReason() {
        return this.replacementReason;
    }

    public void setReplacementReason(String replacementReason) {
        this.replacementReason = replacementReason;
    }

    public String getPrescriptionCode() {
        return this.prescriptionCode;
    }

    public void setPrescriptionCode(String prescriptionCode) {
        this.prescriptionCode = prescriptionCode;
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
