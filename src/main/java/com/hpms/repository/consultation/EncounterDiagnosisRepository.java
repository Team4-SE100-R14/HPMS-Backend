package com.hpms.repository.consultation;

import com.hpms.entity.consultation.EncounterDiagnosis;
import com.hpms.entity.consultation.EncounterDiagnosisId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface EncounterDiagnosisRepository extends JpaRepository<EncounterDiagnosis, EncounterDiagnosisId> {

    @Query("""
            select d from EncounterDiagnosis d
            join fetch d.diagnosis
            where d.encounterId = :encounterId
            order by d.diagnosisStage asc, d.isPrimary desc, d.displayOrder asc, d.icd10Code asc
            """)
    List<EncounterDiagnosis> findByEncounterIdWithDiagnosis(@Param("encounterId") String encounterId);

    @Query("""
            select d from EncounterDiagnosis d
            join fetch d.diagnosis
            where d.encounterId = :encounterId and d.diagnosisStage = :stage
            order by d.isPrimary desc, d.displayOrder asc, d.icd10Code asc
            """)
    List<EncounterDiagnosis> findByEncounterIdAndStageWithDiagnosis(@Param("encounterId") String encounterId,
                                                                    @Param("stage") String stage);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("delete from EncounterDiagnosis d where d.encounterId = :encounterId and d.diagnosisStage = :stage")
    void deleteByEncounterIdAndStage(@Param("encounterId") String encounterId, @Param("stage") String stage);
}
