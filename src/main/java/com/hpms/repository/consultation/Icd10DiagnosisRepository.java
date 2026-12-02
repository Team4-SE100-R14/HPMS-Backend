package com.hpms.repository.consultation;

import com.hpms.entity.consultation.Icd10Diagnosis;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface Icd10DiagnosisRepository extends JpaRepository<Icd10Diagnosis, String> {

    /** The codes that may still be chosen: the catalog a doctor searches. */
    List<Icd10Diagnosis> findByIsActiveTrue();
}
