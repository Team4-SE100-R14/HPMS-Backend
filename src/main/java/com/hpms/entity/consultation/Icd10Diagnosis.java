package com.hpms.entity.consultation;

import jakarta.persistence.*;

/**
 * ICD-10 clinical diagnostic disease catalog.
 */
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

    @Column(name = "is_chronic_disease", nullable = false)
    private Boolean isChronicDisease = false;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public Icd10Diagnosis() {
    }

    public String getIcd10Code() {
        return this.icd10Code;
    }

    public void setIcd10Code(String icd10Code) {
        this.icd10Code = icd10Code;
    }

    public String getDiseaseNameVi() {
        return this.diseaseNameVi;
    }

    public void setDiseaseNameVi(String diseaseNameVi) {
        this.diseaseNameVi = diseaseNameVi;
    }

    public String getDiseaseNameEn() {
        return this.diseaseNameEn;
    }

    public void setDiseaseNameEn(String diseaseNameEn) {
        this.diseaseNameEn = diseaseNameEn;
    }

    public String getSpecialtyGroup() {
        return this.specialtyGroup;
    }

    public void setSpecialtyGroup(String specialtyGroup) {
        this.specialtyGroup = specialtyGroup;
    }

    public Boolean getIsChronicDisease() {
        return this.isChronicDisease;
    }

    public void setIsChronicDisease(Boolean isChronicDisease) {
        this.isChronicDisease = isChronicDisease;
    }

    public Boolean getIsActive() {
        return this.isActive;
    }

    public void setIsActive(Boolean isActive) {
        this.isActive = isActive;
    }

}
