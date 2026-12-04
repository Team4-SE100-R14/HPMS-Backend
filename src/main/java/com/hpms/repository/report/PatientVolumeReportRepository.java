package com.hpms.repository.report;

import com.hpms.entity.consultation.ClinicalEncounter;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Read-only aggregates for UC-REPORT-01A. An intake is an outpatient visit ({@code V}) or an inpatient admission
 * ({@code A}) that happened in the period; a patient with several of them is one patient.
 */
public interface PatientVolumeReportRepository extends Repository<ClinicalEncounter, String> {

    String INTAKE = "WITH intake AS ("
            + "SELECT e.patient_id AS patient_id, e.exam_date_time AS seen_at, 'V' AS kind FROM clinical_encounter e "
            + "WHERE e.exam_date_time >= :start AND e.exam_date_time < :end "
            + "UNION ALL "
            + "SELECT h.patient_id, i.admission_date_time, 'A' FROM inpatient_record i "
            + "JOIN health_record h ON h.record_id = i.record_id "
            + "WHERE i.admission_date_time >= :start AND i.admission_date_time < :end) ";

    interface Totals {
        Long getPatients();

        Long getVisits();

        Long getAdmissions();
    }

    interface ProfileRow {
        String getGender();

        Integer getAge();

        Long getPatients();
    }

    interface PeriodRow {
        String getPeriod();

        Long getPatients();

        Long getIntakes();
    }

    interface OutcomeRow {
        String getOutcome();

        Long getTotal();
    }

    @Query(value = INTAKE + "SELECT COUNT(DISTINCT patient_id) AS patients, "
            + "COUNT(*) FILTER (WHERE kind = 'V') AS visits, COUNT(*) FILTER (WHERE kind = 'A') AS admissions "
            + "FROM intake", nativeQuery = true)
    Totals totals(@Param("start") Instant start, @Param("end") Instant end);

    /** One row per gender and age in years, the age taken on the day of the patient's first intake of the period. */
    @Query(value = INTAKE + "SELECT p.gender AS gender, "
            + "CAST(date_part('year', age(CAST(f.seen_at AT TIME ZONE :zone AS date), p.date_of_birth)) AS int) AS age, "
            + "COUNT(*) AS patients "
            + "FROM (SELECT patient_id, MIN(seen_at) AS seen_at FROM intake GROUP BY patient_id) f "
            + "JOIN patient p ON p.patient_id = f.patient_id GROUP BY 1, 2", nativeQuery = true)
    List<ProfileRow> profile(@Param("start") Instant start, @Param("end") Instant end, @Param("zone") String zone);

    @Query(value = INTAKE + "SELECT to_char(seen_at AT TIME ZONE :zone, :pattern) AS period, "
            + "COUNT(DISTINCT patient_id) AS patients, COUNT(*) AS intakes FROM intake GROUP BY 1 ORDER BY 1",
            nativeQuery = true)
    List<PeriodRow> periods(@Param("start") Instant start, @Param("end") Instant end,
                            @Param("zone") String zone, @Param("pattern") String pattern);

    /** Completed visits by how they ended; a visit with no recorded disposition is {@code UNCLASSIFIED}. */
    @Query(value = "SELECT COALESCE(e.disposition, 'UNCLASSIFIED') AS outcome, COUNT(*) AS total "
            + "FROM clinical_encounter e WHERE e.status = 'COMPLETED' "
            + "AND e.exam_date_time >= :start AND e.exam_date_time < :end GROUP BY 1", nativeQuery = true)
    List<OutcomeRow> outcomes(@Param("start") Instant start, @Param("end") Instant end);
}
