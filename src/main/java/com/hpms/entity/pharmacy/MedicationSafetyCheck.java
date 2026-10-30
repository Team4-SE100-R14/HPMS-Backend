package com.hpms.entity.pharmacy;

import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Safety check audit record for drug allergies and DDI conflicts.
 */
@Entity
@Table(name = "medication_safety_check")
public class MedicationSafetyCheck {

    @Id
    @Column(name = "check_id", length = 50)
    private String checkId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "prescription_id", nullable = false)
    private Prescription prescription;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id", nullable = false)
    private MedicalStaff doctor;

    @Column(name = "evaluation_date_time", nullable = false)
    private Instant evaluationDateTime = Instant.now();

    @Column(name = "allergy_check_result", length = 50)
    private String allergyCheckResult;

    @Column(name = "allergy_severity", length = 50)
    private String allergySeverity;

    @Column(name = "ddi_check_result", length = 50)
    private String ddiCheckResult;

    @Column(name = "ddi_severity", length = 50)
    private String ddiSeverity;

    @Column(name = "warning_list_json", columnDefinition = "jsonb")
    private String warningListJson = "[]";

    @Column(name = "system_decision", nullable = false, length = 30)
    private String systemDecision;

    @Column(name = "clinical_justification", columnDefinition = "TEXT")
    private String clinicalJustification;

    @Column(name = "interaction_source", length = 50)
    private String interactionSource = "rxcheck / internal";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public MedicationSafetyCheck() {
    }

    public String getCheckId() {
        return this.checkId;
    }

    public void setCheckId(String checkId) {
        this.checkId = checkId;
    }

    public Prescription getPrescription() {
        return this.prescription;
    }

    public void setPrescription(Prescription prescription) {
        this.prescription = prescription;
    }

    public MedicalStaff getDoctor() {
        return this.doctor;
    }

    public void setDoctor(MedicalStaff doctor) {
        this.doctor = doctor;
    }

    public Instant getEvaluationDateTime() {
        return this.evaluationDateTime;
    }

    public void setEvaluationDateTime(Instant evaluationDateTime) {
        this.evaluationDateTime = evaluationDateTime;
    }

    public String getAllergyCheckResult() {
        return this.allergyCheckResult;
    }

    public void setAllergyCheckResult(String allergyCheckResult) {
        this.allergyCheckResult = allergyCheckResult;
    }

    public String getAllergySeverity() {
        return this.allergySeverity;
    }

    public void setAllergySeverity(String allergySeverity) {
        this.allergySeverity = allergySeverity;
    }

    public String getDdiCheckResult() {
        return this.ddiCheckResult;
    }

    public void setDdiCheckResult(String ddiCheckResult) {
        this.ddiCheckResult = ddiCheckResult;
    }

    public String getDdiSeverity() {
        return this.ddiSeverity;
    }

    public void setDdiSeverity(String ddiSeverity) {
        this.ddiSeverity = ddiSeverity;
    }

    public String getWarningListJson() {
        return this.warningListJson;
    }

    public void setWarningListJson(String warningListJson) {
        this.warningListJson = warningListJson;
    }

    public String getSystemDecision() {
        return this.systemDecision;
    }

    public void setSystemDecision(String systemDecision) {
        this.systemDecision = systemDecision;
    }

    public String getClinicalJustification() {
        return this.clinicalJustification;
    }

    public void setClinicalJustification(String clinicalJustification) {
        this.clinicalJustification = clinicalJustification;
    }

    public String getInteractionSource() {
        return this.interactionSource;
    }

    public void setInteractionSource(String interactionSource) {
        this.interactionSource = interactionSource;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
