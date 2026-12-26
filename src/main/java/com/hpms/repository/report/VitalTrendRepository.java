package com.hpms.repository.report;

import com.hpms.entity.monitoring.VitalSignsRecord;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Read-only vital sign history of a patient for UC-REPORT-03: every sheet of the patient's outpatient encounters and
 * inpatient stays that was not voided, oldest first, each with whether it ever raised an alert.
 */
public interface VitalTrendRepository extends Repository<VitalSignsRecord, String> {

    interface SheetRow {
        String getVitalsId();

        Instant getRecordedAt();

        Integer getSystolicBp();

        Integer getDiastolicBp();

        Integer getPulseRate();

        Integer getSpo2();

        BigDecimal getTemperature();

        Integer getRespiratoryRate();

        Boolean getAlerted();

        /** Comma-separated breached parameter names for this sheet (empty string when none; null only on legacy stubs). */
        default String getAlertedParameters() {
            return null;
        }
    }

    @Query(value = "SELECT v.vitals_id AS \"vitalsId\", v.recorded_date_time AS \"recordedAt\", "
            + "v.systolic_bp AS \"systolicBp\", v.diastolic_bp AS \"diastolicBp\", v.pulse_rate AS \"pulseRate\", "
            + "v.spo2 AS \"spo2\", v.temperature AS \"temperature\", v.respiratory_rate AS \"respiratoryRate\", "
            + "EXISTS (SELECT 1 FROM medical_alert a WHERE a.vitals_id = v.vitals_id) AS \"alerted\", "
            + "COALESCE((SELECT string_agg(DISTINCT p.parameter_name, ',') "
            + "FROM medical_alert a JOIN medical_alert_parameter p ON p.alert_id = a.alert_id "
            + "WHERE a.vitals_id = v.vitals_id), '') AS \"alertedParameters\" "
            + "FROM vital_signs_record v "
            + "WHERE v.voided_at IS NULL AND ("
            + "v.encounter_id IN (SELECT e.encounter_id FROM clinical_encounter e WHERE e.patient_id = :patientId) "
            + "OR v.inpatient_id IN (SELECT i.inpatient_id FROM inpatient_record i "
            + "JOIN health_record h ON h.record_id = i.record_id WHERE h.patient_id = :patientId)) "
            + "ORDER BY v.recorded_date_time ASC, v.vitals_id ASC", nativeQuery = true)
    List<SheetRow> sheetsOf(@Param("patientId") String patientId);
}
