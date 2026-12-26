package com.hpms.repository.report;

import com.hpms.entity.prescription.Prescription;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Read-only rows for UC-REPORT-04: every locked prescription of the period that still stands (one that a locked
 * replacement took over is left out), with its latest safety check, or nulls where it has none.
 * The latest check is the one the lock rule reads: newest evaluation, then highest check id.
 */
public interface MedicationSafetyReportRepository extends Repository<Prescription, String> {

    interface CaseRow {
        String getPrescriptionId();

        String getPrescriptionCode();

        String getDoctorId();

        String getDoctorName();

        Instant getPrescribedAt();

        /** Null when the prescription has no safety check at all. */
        String getCheckId();

        String getDecision();

        String getJustification();

        /** The stored warning cards as JSON text. */
        String getWarnings();
    }

    /**
     * @param doctorId null for every doctor
     * @param namePattern a LIKE pattern for the ingredient or trade name, null for every medication
     * @param code the raw text, matched exactly against the medication code
     */
    @Query(value = "SELECT p.prescription_id AS \"prescriptionId\", p.prescription_code AS \"prescriptionCode\", "
            + "p.doctor_id AS \"doctorId\", s.full_name AS \"doctorName\", p.prescribed_date_time AS \"prescribedAt\", "
            + "c.check_id AS \"checkId\", c.system_decision AS \"decision\", "
            + "c.clinical_justification AS \"justification\", CAST(c.warning_list_json AS text) AS \"warnings\" "
            + "FROM prescription p JOIN medical_staff s ON s.staff_id = p.doctor_id "
            + "LEFT JOIN LATERAL (SELECT m.* FROM medication_safety_check m WHERE m.prescription_id = p.prescription_id "
            + "ORDER BY m.evaluation_date_time DESC, m.check_id DESC LIMIT 1) c ON TRUE "
            + "WHERE p.status = 'LOCKED' AND p.prescribed_date_time >= :start AND p.prescribed_date_time < :end "
            + "AND (NOT EXISTS (SELECT 1 FROM prescription r WHERE r.parent_prescription_id = p.prescription_id "
            + "AND r.status = 'LOCKED') OR c.system_decision = 'WARNING' OR c.clinical_justification IS NOT NULL) "
            + "AND (CAST(:doctorId AS text) IS NULL OR p.doctor_id = :doctorId) "
            + "AND (CAST(:namePattern AS text) IS NULL OR EXISTS (SELECT 1 FROM prescription_detail d "
            + "JOIN medication md ON md.medication_id = d.medication_id WHERE d.prescription_id = p.prescription_id "
            + "AND (md.active_ingredient ILIKE :namePattern ESCAPE '\\' OR md.commercial_name ILIKE :namePattern "
            + "ESCAPE '\\' OR md.medication_code = :code))) "
            + "ORDER BY p.prescribed_date_time DESC, p.prescription_id DESC", nativeQuery = true)
    List<CaseRow> cases(@Param("start") Instant start, @Param("end") Instant end,
                        @Param("doctorId") String doctorId, @Param("namePattern") String namePattern,
                        @Param("code") String code);
}
