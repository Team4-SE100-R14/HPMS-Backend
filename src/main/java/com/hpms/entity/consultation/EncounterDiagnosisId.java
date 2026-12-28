package com.hpms.entity.consultation;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/** Composite primary key for {@link EncounterDiagnosis}. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class EncounterDiagnosisId implements Serializable {
    private String encounterId;
    private String diagnosisStage;
    private String icd10Code;
}
