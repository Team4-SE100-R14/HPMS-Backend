package com.hpms.repository.report;

import com.hpms.entity.consultation.ClinicalEncounter;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Read-only aggregates of the monthly operational metrics (UC-REPORT-07). Every figure is hospital-level:
 * no patient identifier is selected or returned, which is what keeps the AI payload de-identified.
 *
 * <p>The ranges are half-open instants {@code [start, end)}. A bed is occupied for the part of the month that an
 * inpatient record overlaps it; a record still being treated counts up to {@code now}.
 */
public interface MonthlyMetricsRepository extends Repository<ClinicalEncounter, String> {

    interface VisitRow {
        /** Every encounter of the month, whatever its state. */
        Long getTotal();

        Long getEmergency();

        Long getNonEmergency();

        Long getDischargedHome();

        Long getAdmitted();

        Long getTransferred();

        /** Completed visits whose disposition was not recorded. */
        Long getUnclassified();
    }

    interface InpatientRow {
        Long getAdmissions();

        Long getDischarges();

        /** Null when no record was discharged in the month. */
        Double getAverageStayDays();
    }

    interface BedRow {
        Long getTotalBeds();

        Double getOccupiedBedDays();

        Long getMaintenanceEvents();
    }

    interface MedicationRow {
        Long getLockedPrescriptions();

        Long getSafetyOverrides();
    }

    /** One row per department for the data-lake feed. */
    interface DepartmentVisitRow {
        String getDepartmentCode();

        Long getOutpatientVisits();
    }

    interface DepartmentInpatientRow {
        String getDepartmentCode();

        Long getInpatientAdmissions();
    }

    interface DepartmentBedRow {
        String getDepartmentCode();

        Long getTotalBeds();

        Double getOccupiedBedDays();
    }

    @Query(value = "SELECT COUNT(*) AS \"total\", "
            + "COUNT(*) FILTER (WHERE acuity_category = 'EMERGENCY') AS \"emergency\", "
            + "COUNT(*) FILTER (WHERE acuity_category = 'NON_EMERGENCY') AS \"nonEmergency\", "
            + "COUNT(*) FILTER (WHERE status = 'COMPLETED' AND disposition = 'OUTPATIENT_COMPLETED') "
            + "AS \"dischargedHome\", "
            + "COUNT(*) FILTER (WHERE status = 'COMPLETED' AND disposition = 'INPATIENT_ADMISSION') AS \"admitted\", "
            + "COUNT(*) FILTER (WHERE status = 'COMPLETED' AND disposition = 'TRANSFER_OUT') AS \"transferred\", "
            + "COUNT(*) FILTER (WHERE status = 'COMPLETED' AND disposition IS NULL) AS \"unclassified\" "
            + "FROM clinical_encounter WHERE exam_date_time >= :start AND exam_date_time < :end", nativeQuery = true)
    VisitRow visits(@Param("start") Instant start, @Param("end") Instant end);

    @Query(value = "SELECT "
            + "COUNT(*) FILTER (WHERE admission_date_time >= :start AND admission_date_time < :end) AS \"admissions\", "
            + "COUNT(*) FILTER (WHERE status = 'DISCHARGED' AND discharge_date_time >= :start "
            + "AND discharge_date_time < :end) AS \"discharges\", "
            + "AVG(EXTRACT(EPOCH FROM (discharge_date_time - admission_date_time)) / 86400.0) "
            + "FILTER (WHERE status = 'DISCHARGED' AND discharge_date_time >= :start "
            + "AND discharge_date_time < :end) AS \"averageStayDays\" "
            + "FROM inpatient_record", nativeQuery = true)
    InpatientRow inpatients(@Param("start") Instant start, @Param("end") Instant end);

    @Query(value = "SELECT "
            + "(SELECT COUNT(*) FROM bed b JOIN department d ON d.department_code = b.department_code "
            + "WHERE d.department_type = 'INPATIENT') AS \"totalBeds\", "
            + "(SELECT COALESCE(SUM(EXTRACT(EPOCH FROM (LEAST(COALESCE(i.discharge_date_time, :now), :end) "
            + "- GREATEST(i.admission_date_time, :start))) / 86400.0), 0) FROM inpatient_record i "
            + "WHERE i.admission_date_time < :end AND COALESCE(i.discharge_date_time, :now) > :start) "
            + "AS \"occupiedBedDays\", "
            + "(SELECT COUNT(*) FROM bed_status_history h WHERE h.new_status = 'MAINTENANCE' "
            + "AND h.changed_at >= :start AND h.changed_at < :end) AS \"maintenanceEvents\"", nativeQuery = true)
    BedRow beds(@Param("start") Instant start, @Param("end") Instant end, @Param("now") Instant now);

    /**
     * Locked prescriptions of the month, and the locked prescriptions whose latest safety check was a warning that
     * the doctor overrode with a clinical justification for a moderate interaction.
     */
    @Query(value = "SELECT "
            + "(SELECT COUNT(*) FROM prescription p WHERE p.status = 'LOCKED' "
            + "AND p.prescribed_date_time >= :start AND p.prescribed_date_time < :end) AS \"lockedPrescriptions\", "
            + "(SELECT COUNT(*) FROM prescription p "
            + "JOIN LATERAL (SELECT m.* FROM medication_safety_check m "
            + "WHERE m.prescription_id = p.prescription_id "
            + "ORDER BY m.evaluation_date_time DESC, m.check_id DESC LIMIT 1) c ON TRUE "
            + "WHERE p.status = 'LOCKED' AND p.prescribed_date_time >= :start AND p.prescribed_date_time < :end "
            + "AND c.system_decision = 'WARNING' AND c.clinical_justification IS NOT NULL "
            + "AND btrim(c.clinical_justification) <> '' "
            + "AND c.warning_list_json @> '[{\"severity\":\"MODERATE\"}]'::jsonb) AS \"safetyOverrides\"",
            nativeQuery = true)
    MedicationRow medications(@Param("start") Instant start, @Param("end") Instant end);

    /** Outpatient visits of the month grouped by the department of the treating doctor. */
    @Query(value = "SELECT ms.department_code AS \"departmentCode\", COUNT(*) AS \"outpatientVisits\" "
            + "FROM clinical_encounter ce JOIN medical_staff ms ON ms.staff_id = ce.doctor_id "
            + "WHERE ce.exam_date_time >= :start AND ce.exam_date_time < :end "
            + "AND ms.department_code IS NOT NULL "
            + "GROUP BY ms.department_code ORDER BY ms.department_code", nativeQuery = true)
    List<DepartmentVisitRow> visitsByDepartment(@Param("start") Instant start, @Param("end") Instant end);

    /** Inpatient admissions of the month grouped by the admitting department. */
    @Query(value = "SELECT ir.admitting_department_code AS \"departmentCode\", "
            + "COUNT(*) AS \"inpatientAdmissions\" FROM inpatient_record ir "
            + "WHERE ir.admission_date_time >= :start AND ir.admission_date_time < :end "
            + "GROUP BY ir.admitting_department_code ORDER BY ir.admitting_department_code", nativeQuery = true)
    List<DepartmentInpatientRow> inpatientsByDepartment(@Param("start") Instant start, @Param("end") Instant end);

    /**
     * Every active inpatient department with its beds and occupied bed-days of the month. A department with no bed
     * still appears so the lakehouse sees it; its occupancy rate is then 0.
     */
    @Query(value = "WITH depts AS (SELECT department_code FROM department "
            + "WHERE department_type = 'INPATIENT' AND is_active), "
            + "beds AS (SELECT department_code, COUNT(*) AS total_beds FROM bed GROUP BY department_code), "
            + "occ AS (SELECT i.admitting_department_code AS department_code, "
            + "SUM(EXTRACT(EPOCH FROM (LEAST(COALESCE(i.discharge_date_time, :now), :end) "
            + "- GREATEST(i.admission_date_time, :start))) / 86400.0) AS occupied_bed_days "
            + "FROM inpatient_record i WHERE i.admission_date_time < :end "
            + "AND COALESCE(i.discharge_date_time, :now) > :start GROUP BY i.admitting_department_code) "
            + "SELECT d.department_code AS \"departmentCode\", COALESCE(b.total_beds, 0) AS \"totalBeds\", "
            + "COALESCE(o.occupied_bed_days, 0) AS \"occupiedBedDays\" "
            + "FROM depts d LEFT JOIN beds b ON b.department_code = d.department_code "
            + "LEFT JOIN occ o ON o.department_code = d.department_code ORDER BY d.department_code",
            nativeQuery = true)
    List<DepartmentBedRow> bedsByDepartment(@Param("start") Instant start, @Param("end") Instant end,
                                            @Param("now") Instant now);
}
