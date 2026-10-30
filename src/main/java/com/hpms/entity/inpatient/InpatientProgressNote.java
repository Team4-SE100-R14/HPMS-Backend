package com.hpms.entity.inpatient;

import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Daily shift progress note for hospitalized patients.
 */
@Entity
@Table(name = "inpatient_progress_note")
public class InpatientProgressNote {

    @Id
    @Column(name = "note_id", length = 50)
    private String noteId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inpatient_id", nullable = false)
    private InpatientRecord inpatientRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id", nullable = false)
    private MedicalStaff doctor;

    @Column(name = "note_date_time", nullable = false)
    private Instant noteDateTime = Instant.now();

    @Column(name = "clinical_narrative", nullable = false, columnDefinition = "TEXT")
    private String clinicalNarrative;

    @Column(name = "care_instructions", columnDefinition = "TEXT")
    private String careInstructions;

    @Column(name = "is_locked", nullable = false)
    private Boolean isLocked = false;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public InpatientProgressNote() {
    }

    public String getNoteId() {
        return this.noteId;
    }

    public void setNoteId(String noteId) {
        this.noteId = noteId;
    }

    public InpatientRecord getInpatientRecord() {
        return this.inpatientRecord;
    }

    public void setInpatientRecord(InpatientRecord inpatientRecord) {
        this.inpatientRecord = inpatientRecord;
    }

    public MedicalStaff getDoctor() {
        return this.doctor;
    }

    public void setDoctor(MedicalStaff doctor) {
        this.doctor = doctor;
    }

    public Instant getNoteDateTime() {
        return this.noteDateTime;
    }

    public void setNoteDateTime(Instant noteDateTime) {
        this.noteDateTime = noteDateTime;
    }

    public String getClinicalNarrative() {
        return this.clinicalNarrative;
    }

    public void setClinicalNarrative(String clinicalNarrative) {
        this.clinicalNarrative = clinicalNarrative;
    }

    public String getCareInstructions() {
        return this.careInstructions;
    }

    public void setCareInstructions(String careInstructions) {
        this.careInstructions = careInstructions;
    }

    public Boolean getIsLocked() {
        return this.isLocked;
    }

    public void setIsLocked(Boolean isLocked) {
        this.isLocked = isLocked;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
