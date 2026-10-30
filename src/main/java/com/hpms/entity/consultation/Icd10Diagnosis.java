package com.hpms.entity.consultation;

import lombok.*;
import jakarta.persistence.*;

/**
 * ICD-10 clinical diagnostic disease catalog.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "icd10_diagnosis")
public class Icd10Diagnosis {

    @Id
    @Column(name = "icd10_code", length = 20)
    private String icd10Code;

    @Column(name = "disease_name_vi", nullable = false)
    private String diseaseNameVi;

    @Column(name = "disease_name_en")
    private String diseaseNameEn;

    @Column(name = "specialty_group", length = 100)
    private String specialtyGroup;

    @Builder.Default
    @Column(name = "is_chronic_disease", nullable = false)
    private Boolean isChronicDisease = false;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;
}
