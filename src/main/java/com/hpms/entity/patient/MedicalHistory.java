package com.hpms.entity.patient;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Patient past and ongoing medical conditions.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "medical_history")
public class MedicalHistory {

    @Id
    @Column(name = "history_id", length = 50)
    private String historyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "record_id", nullable = false)
    private HealthRecord healthRecord;

    /** Code of the ICD-10 catalog; empty for a condition that was entered without one. */
    @Column(name = "icd10_code", length = 20)
    private String icd10Code;

    @Column(name = "condition_name", nullable = false)
    private String conditionName;

    @Column(name = "diagnosis_date", nullable = false)
    private LocalDate diagnosisDate;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    /** Doctor who recorded the entry; empty for entries written before this was kept. */
    @Column(name = "recorded_by_staff_id", length = 50)
    private String recordedByStaffId;

    /** Visit the entry was recorded in. */
    @Column(name = "encounter_id", length = 50)
    private String encounterId;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
