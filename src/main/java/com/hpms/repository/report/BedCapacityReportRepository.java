package com.hpms.repository.report;

import com.hpms.entity.inpatient.Bed;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Read-only aggregates for UC-REPORT-01B. {@code department} is a department code, or null for every inpatient
 * department; it is cast so that PostgreSQL can type a null parameter.
 */
public interface BedCapacityReportRepository extends Repository<Bed, String> {

    String IN_SCOPE = "d.department_type = 'INPATIENT' "
            + "AND (CAST(:department AS text) IS NULL OR d.department_code = :department) ";

    interface BedCountRow {
        String getDepartmentCode();

        String getDepartmentName();

        String getStatus();

        Long getTotal();
    }

    interface StayRow {
        /** Mean length of stay in days; null when no record qualifies. */
        Double getDays();

        Long getRecords();
    }

    interface UsageRow {
        String getHistoryId();

        String getBedId();

        String getRoomNumber();

        String getDepartmentCode();

        String getInpatientId();

        String getPatientId();

        Instant getStartTime();

        Instant getEndTime();

        String getReleaseReason();
    }

    @Query(value = "SELECT d.department_code AS \"departmentCode\", d.department_name AS \"departmentName\", "
            + "b.bed_status AS \"status\", COUNT(*) AS \"total\" FROM bed b "
            + "JOIN department d ON d.department_code = b.department_code WHERE " + IN_SCOPE
            + "GROUP BY d.department_code, d.department_name, b.bed_status", nativeQuery = true)
    List<BedCountRow> bedCounts(@Param("department") String department);

    /**
     * Mean stay of the admitted and discharged records of the scope: discharge minus admission, or {@code now}
     * minus admission while the patient is still being treated.
     */
    @Query(value = "SELECT AVG(EXTRACT(EPOCH FROM (COALESCE(i.discharge_date_time, :now) - i.admission_date_time))) "
            + "/ 86400.0 AS \"days\", COUNT(*) AS \"records\" FROM inpatient_record i "
            + "JOIN department d ON d.department_code = i.admitting_department_code "
            + "WHERE i.status IN ('UNDER_TREATMENT', 'DISCHARGED') AND i.admission_date_time <= :now AND " + IN_SCOPE,
            nativeQuery = true)
    StayRow averageStay(@Param("department") String department, @Param("now") Instant now);

    @Query(value = "SELECT u.history_id AS \"historyId\", u.bed_id AS \"bedId\", b.room_number AS \"roomNumber\", "
            + "b.department_code AS \"departmentCode\", u.inpatient_id AS \"inpatientId\", "
            + "h.patient_id AS \"patientId\", u.start_time AS \"startTime\", u.end_time AS \"endTime\", "
            + "u.release_reason AS \"releaseReason\" FROM bed_usage_history u "
            + "JOIN bed b ON b.bed_id = u.bed_id JOIN department d ON d.department_code = b.department_code "
            + "JOIN inpatient_record i ON i.inpatient_id = u.inpatient_id "
            + "JOIN health_record h ON h.record_id = i.record_id WHERE " + IN_SCOPE
            + "ORDER BY u.start_time DESC, u.history_id DESC",
            countQuery = "SELECT COUNT(*) FROM bed_usage_history u JOIN bed b ON b.bed_id = u.bed_id "
                    + "JOIN department d ON d.department_code = b.department_code WHERE " + IN_SCOPE,
            nativeQuery = true)
    Page<UsageRow> usageHistory(@Param("department") String department, Pageable pageable);
}
