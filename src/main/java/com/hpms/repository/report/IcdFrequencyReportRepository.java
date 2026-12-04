package com.hpms.repository.report;

import com.hpms.entity.consultation.ClinicalEncounter;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Read-only aggregates for UC-REPORT-02. A case is a signed-off outpatient encounter ({@code COMPLETED}, locked) or a
 * discharged and locked inpatient record in the period; each has one diagnosis, so one record is one case. A case
 * whose code is missing or not in the ICD-10 catalogue is not counted by code, only reported as unmapped.
 * {@code gender}, {@code minAge} and {@code maxAge} are optional filters (the casts let PostgreSQL type a null).
 */
public interface IcdFrequencyReportRepository extends Repository<ClinicalEncounter, String> {

    String CASES = "WITH cases AS ("
            + "SELECT e.final_icd10_code AS code, p.gender AS gender, "
            + "date_part('year', age(CAST(COALESCE(e.completion_time, e.exam_date_time) AT TIME ZONE :zone AS date), "
            + "p.date_of_birth)) AS age FROM clinical_encounter e JOIN patient p ON p.patient_id = e.patient_id "
            + "WHERE e.status = 'COMPLETED' AND e.is_locked "
            + "AND COALESCE(e.completion_time, e.exam_date_time) >= :start "
            + "AND COALESCE(e.completion_time, e.exam_date_time) < :end "
            + "UNION ALL "
            + "SELECT i.icd10_code, p.gender, "
            + "date_part('year', age(CAST(i.discharge_date_time AT TIME ZONE :zone AS date), p.date_of_birth)) "
            + "FROM inpatient_record i JOIN health_record h ON h.record_id = i.record_id "
            + "JOIN patient p ON p.patient_id = h.patient_id "
            + "WHERE i.status = 'DISCHARGED' AND i.locked_at IS NOT NULL "
            + "AND i.discharge_date_time >= :start AND i.discharge_date_time < :end), "
            + "filtered AS (SELECT code FROM cases "
            + "WHERE (CAST(:gender AS text) IS NULL OR gender = :gender) "
            + "AND (CAST(:minAge AS int) IS NULL OR age >= :minAge) "
            + "AND (CAST(:maxAge AS int) IS NULL OR age <= :maxAge)) ";

    interface RankRow {
        String getCode();

        String getName();

        Long getTotal();
    }

    interface CountRow {
        Long getValid();

        Long getUnmapped();
    }

    @Query(value = CASES + "SELECT d.icd10_code AS \"code\", d.disease_name_vi AS \"name\", COUNT(*) AS \"total\" "
            + "FROM filtered f JOIN icd10_diagnosis d ON d.icd10_code = f.code "
            + "GROUP BY d.icd10_code, d.disease_name_vi ORDER BY COUNT(*) DESC, d.icd10_code ASC LIMIT :top",
            nativeQuery = true)
    List<RankRow> ranking(@Param("start") Instant start, @Param("end") Instant end, @Param("zone") String zone,
                          @Param("gender") String gender, @Param("minAge") Integer minAge,
                          @Param("maxAge") Integer maxAge, @Param("top") int top);

    @Query(value = CASES + "SELECT COUNT(*) FILTER (WHERE d.icd10_code IS NOT NULL) AS \"valid\", "
            + "COUNT(*) FILTER (WHERE d.icd10_code IS NULL) AS \"unmapped\" "
            + "FROM filtered f LEFT JOIN icd10_diagnosis d ON d.icd10_code = f.code", nativeQuery = true)
    CountRow counts(@Param("start") Instant start, @Param("end") Instant end, @Param("zone") String zone,
                    @Param("gender") String gender, @Param("minAge") Integer minAge,
                    @Param("maxAge") Integer maxAge);
}
