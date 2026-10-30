package com.hpms.entity.prescription;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Hospital pharmaceutical medication formulary.
 */
@Entity
@Table(name = "medication")
public class Medication {

    @Id
    @Column(name = "medication_id", length = 50)
    private String medicationId;

    @Column(name = "commercial_name", nullable = false)
    private String commercialName;

    @Column(name = "active_ingredient", nullable = false)
    private String activeIngredient;

    @Column(name = "dosage_strength", nullable = false, length = 100)
    private String dosageStrength;

    @Column(name = "unit_of_measure", nullable = false, length = 50)
    private String unitOfMeasure;

    @Column(name = "administration_route", nullable = false, length = 50)
    private String administrationRoute;

    @Column(name = "medication_code", length = 50, unique = true)
    private String medicationCode;

    @Column(name = "dosage_form", length = 100)
    private String dosageForm;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public Medication() {
    }

    public String getMedicationId() {
        return this.medicationId;
    }

    public void setMedicationId(String medicationId) {
        this.medicationId = medicationId;
    }

    public String getCommercialName() {
        return this.commercialName;
    }

    public void setCommercialName(String commercialName) {
        this.commercialName = commercialName;
    }

    public String getActiveIngredient() {
        return this.activeIngredient;
    }

    public void setActiveIngredient(String activeIngredient) {
        this.activeIngredient = activeIngredient;
    }

    public String getDosageStrength() {
        return this.dosageStrength;
    }

    public void setDosageStrength(String dosageStrength) {
        this.dosageStrength = dosageStrength;
    }

    public String getUnitOfMeasure() {
        return this.unitOfMeasure;
    }

    public void setUnitOfMeasure(String unitOfMeasure) {
        this.unitOfMeasure = unitOfMeasure;
    }

    public String getAdministrationRoute() {
        return this.administrationRoute;
    }

    public void setAdministrationRoute(String administrationRoute) {
        this.administrationRoute = administrationRoute;
    }

    public String getMedicationCode() {
        return this.medicationCode;
    }

    public void setMedicationCode(String medicationCode) {
        this.medicationCode = medicationCode;
    }

    public String getDosageForm() {
        return this.dosageForm;
    }

    public void setDosageForm(String dosageForm) {
        this.dosageForm = dosageForm;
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
