package com.hpms.repository.patient;

import com.hpms.entity.patient.MedicalHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicalHistoryRepository extends JpaRepository<MedicalHistory, String> {

    /** A condition, only when it belongs to this health record. */
    Optional<MedicalHistory> findByHistoryIdAndHealthRecord_RecordId(String historyId, String recordId);

    /**
     * The conditions on a health record: the ones still going on first, then the most recently diagnosed. A single
     * query that reads only the columns a screen needs, with the chronic flag of the ICD-10 catalog.
     */
    @Query("select new com.hpms.repository.patient.MedicalHistoryRow("
            + "h.historyId, h.icd10Code, h.conditionName, h.diagnosisDate, h.description, h.status, "
            + "coalesce(i.isChronicDisease, false)) "
            + "from MedicalHistory h left join Icd10Diagnosis i on i.icd10Code = h.icd10Code "
            + "where h.healthRecord.recordId = :recordId "
            + "order by case when h.status = 'ONGOING' then 0 else 1 end, h.diagnosisDate desc, h.historyId")
    List<MedicalHistoryRow> findRowsByRecordId(@Param("recordId") String recordId);
}
