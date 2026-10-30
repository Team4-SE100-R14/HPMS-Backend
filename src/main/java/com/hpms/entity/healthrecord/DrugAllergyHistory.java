package com.hpms.entity.healthrecord;

import com.hpms.entity.identity.Patient;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Patient pharmaceutical allergen sensitivity.
 */
@Entity
@Table(name = "drug_allergy_history")
public class DrugAllergyHistory {

    @Id
    @Column(name = "allergy_id", length = 50)
    private String allergyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @Column(name = "active_ingredient", nullable = false)
    private String activeIngredient;

    @Column(name = "severity", nullable = false, length = 30)
    private String severity;

    @Column(name = "clinical_manifestation", columnDefinition = "TEXT")
    private String clinicalManifestation;

    @Column(name = "recorded_date", nullable = false)
    private LocalDate recordedDate = LocalDate.now();

    @Column(name = "allergy_code", length = 20)
    private String allergyCode;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public DrugAllergyHistory() {
    }

    public String getAllergyId() {
        return this.allergyId;
    }

    public void setAllergyId(String allergyId) {
        this.allergyId = allergyId;
    }

    public Patient getPatient() {
        return this.patient;
    }

    public void setPatient(Patient patient) {
        this.patient = patient;
    }

    public String getActiveIngredient() {
        return this.activeIngredient;
    }

    public void setActiveIngredient(String activeIngredient) {
        this.activeIngredient = activeIngredient;
    }

    public String getSeverity() {
        return this.severity;
    }

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    public String getClinicalManifestation() {
        return this.clinicalManifestation;
    }

    public void setClinicalManifestation(String clinicalManifestation) {
        this.clinicalManifestation = clinicalManifestation;
    }

    public LocalDate getRecordedDate() {
        return this.recordedDate;
    }

    public void setRecordedDate(LocalDate recordedDate) {
        this.recordedDate = recordedDate;
    }

    public String getAllergyCode() {
        return this.allergyCode;
    }

    public void setAllergyCode(String allergyCode) {
        this.allergyCode = allergyCode;
    }

    public Boolean getIsActive() {
        return this.isActive;
    }

    public void setIsActive(Boolean isActive) {
        this.isActive = isActive;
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
