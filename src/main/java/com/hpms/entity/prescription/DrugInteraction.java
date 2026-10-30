package com.hpms.entity.prescription;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Drug-drug interaction matrix and severity level.
 */
@Entity
@Table(name = "drug_interaction")
public class DrugInteraction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "interaction_id")
    private Long interactionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_medication_id", nullable = false)
    private Medication primaryMedication;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interacting_medication_id", nullable = false)
    private Medication interactingMedication;

    @Column(name = "severity_level", nullable = false, length = 50)
    private String severityLevel;

    @Column(name = "clinical_effect_description", nullable = false, columnDefinition = "TEXT")
    private String clinicalEffectDescription;

    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    public DrugInteraction() {
    }

    public Long getInteractionId() {
        return this.interactionId;
    }

    public void setInteractionId(Long interactionId) {
        this.interactionId = interactionId;
    }

    public Medication getPrimaryMedication() {
        return this.primaryMedication;
    }

    public void setPrimaryMedication(Medication primaryMedication) {
        this.primaryMedication = primaryMedication;
    }

    public Medication getInteractingMedication() {
        return this.interactingMedication;
    }

    public void setInteractingMedication(Medication interactingMedication) {
        this.interactingMedication = interactingMedication;
    }

    public String getSeverityLevel() {
        return this.severityLevel;
    }

    public void setSeverityLevel(String severityLevel) {
        this.severityLevel = severityLevel;
    }

    public String getClinicalEffectDescription() {
        return this.clinicalEffectDescription;
    }

    public void setClinicalEffectDescription(String clinicalEffectDescription) {
        this.clinicalEffectDescription = clinicalEffectDescription;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
