package com.hpms.entity.consultation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One ICD-10 diagnosis recorded on a clinical encounter (either primary or secondary/comorbid),
 * scoped to either the PRELIMINARY or FINAL stage.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "encounter_diagnosis")
@IdClass(EncounterDiagnosisId.class)
public class EncounterDiagnosis {

    @Id
    @Column(name = "encounter_id", length = 50, nullable = false)
    private String encounterId;

    @Id
    @Column(name = "diagnosis_stage", length = 20, nullable = false)
    private String diagnosisStage;

    @Id
    @Column(name = "icd10_code", length = 20, nullable = false)
    private String icd10Code;

    @Builder.Default
    @Column(name = "is_primary", nullable = false)
    private Boolean isPrimary = false;

    @Builder.Default
    @Column(name = "display_order", nullable = false)
    private Integer displayOrder = 0;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "icd10_code", insertable = false, updatable = false)
    private Icd10Diagnosis diagnosis;
}
