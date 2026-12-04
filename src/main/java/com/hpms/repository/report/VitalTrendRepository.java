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
    }

    @Query(value = "SELECT v.vitals_id AS \"vitalsId\", v.recorded_date_time AS \"recordedAt\", "
            + "v.systolic_bp AS \"systolicBp\", v.diastolic_bp AS \"diastolicBp\", v.pulse_rate AS \"pulseRate\", "
            + "v.spo2 AS \"spo2\", v.temperature AS \"temperature\", v.respiratory_rate AS \"respiratoryRate\", "
            + "EXISTS (SELECT 1 FROM medical_alert a WHERE a.vitals_id = v.vitals_id) AS \"alerted\" "
            + "FROM vital_signs_record v "
            + "LEFT JOIN clinical_encounter e ON e.encounter_id = v.encounter_id "
            + "LEFT JOIN inpatient_record i ON i.inpatient_id = v.inpatient_id "
            + "LEFT JOIN health_record h ON h.record_id = i.record_id "
            + "WHERE v.voided_at IS NULL AND COALESCE(e.patient_id, h.patient_id) = :patientId "
            + "ORDER BY v.recorded_date_time ASC, v.vitals_id ASC", nativeQuery = true)
    List<SheetRow> sheetsOf(@Param("patientId") String patientId);
}
