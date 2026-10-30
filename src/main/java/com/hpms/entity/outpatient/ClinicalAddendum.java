package com.hpms.entity.outpatient;

import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Post-lock addendum appended to a locked clinical encounter.
 */
@Entity
@Table(name = "clinical_addendum")
public class ClinicalAddendum {

    @Id
    @Column(name = "addendum_id", length = 50)
    private String addendumId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id", nullable = false)
    private ClinicalEncounter encounter;

    @Column(name = "addendum_content", nullable = false, columnDefinition = "TEXT")
    private String addendumContent;

    @Column(name = "reason_for_addendum", nullable = false)
    private String reasonForAddendum;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_doctor_id", nullable = false)
    private MedicalStaff createdByDoctor;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "is_locked", nullable = false)
    private Boolean isLocked = true;

    public ClinicalAddendum() {
    }

    public String getAddendumId() {
        return this.addendumId;
    }

    public void setAddendumId(String addendumId) {
        this.addendumId = addendumId;
    }

    public ClinicalEncounter getEncounter() {
        return this.encounter;
    }

    public void setEncounter(ClinicalEncounter encounter) {
        this.encounter = encounter;
    }

    public String getAddendumContent() {
        return this.addendumContent;
    }

    public void setAddendumContent(String addendumContent) {
        this.addendumContent = addendumContent;
    }

    public String getReasonForAddendum() {
        return this.reasonForAddendum;
    }

    public void setReasonForAddendum(String reasonForAddendum) {
        this.reasonForAddendum = reasonForAddendum;
    }

    public MedicalStaff getCreatedByDoctor() {
        return this.createdByDoctor;
    }

    public void setCreatedByDoctor(MedicalStaff createdByDoctor) {
        this.createdByDoctor = createdByDoctor;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Boolean getIsLocked() {
        return this.isLocked;
    }

    public void setIsLocked(Boolean isLocked) {
        this.isLocked = isLocked;
    }

}
