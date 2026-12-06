package com.hpms.integration.report;

import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.analytics.MonthlyMetricsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.YearMonth;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** UC-REPORT-07 metrics against a real PostgreSQL: every aggregate is de-identified and boundary-correct. */
class MonthlyMetricsIntegrationTest extends AbstractIntegrationTest {

    @Autowired private MonthlyMetricsService service;
    @Autowired private JdbcTemplate jdbc;

    private ReportIntegrationFixture fixture;
    private String ward;

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
        ward = "W_AI_INPATIENT";
        fixture.department(ward, "INPATIENT");
    }

    @Test
    @DisplayName("One month is aggregated from visits, beds, diagnoses and prescriptions without any patient identifier")
    void aggregatesOneMonth() {
        String doctor = fixture.staff("DOCTOR")[1];
        fixture.icd("J00", "Viêm mũi họng cấp");
        String first = fixture.patient("MALE", "1990-01-01");
        String second = fixture.patient("FEMALE", "1985-01-01");
        visit(first, "2026-01-05T03:00:00Z", "EMERGENCY", "OUTPATIENT_COMPLETED", null);
        visit(second, "2026-01-06T03:00:00Z", "NON_EMERGENCY", "TRANSFER_OUT", null);
        fixture.diagnosedVisit(first, "2026-01-05T03:00:00Z", "J00", doctor);
        fixture.diagnosedVisit(second, "2026-01-06T03:00:00Z", "J00", doctor);
        fixture.admission(first, ward, "2026-01-01T03:00:00Z", "2026-01-11T03:00:00Z");
        fixture.bed(ward, "AVAILABLE");
        String maintenanceBed = fixture.bed(ward, "OCCUPIED");
        jdbc.update("INSERT INTO bed_status_history (bed_status_history_id, bed_id, old_status, new_status, "
                + "changed_at, reason) VALUES (?, ?, 'AVAILABLE', 'MAINTENANCE', CAST(? AS timestamptz), 'repair')",
                "bsh_" + UUID.randomUUID(), maintenanceBed, "2026-01-05T03:00:00Z");
        lockedPrescription(first, doctor, "2026-01-07T03:00:00Z");

        MonthlyMetricsReportResponse report = service.generateForEvaluationMonth(YearMonth.of(2026, 1));
        MonthlyMetricsResponse month = report.months().get(0);

        assertThat(report.evaluationMonth()).isEqualTo("2026-01");
        assertThat(report.months()).extracting(MonthlyMetricsResponse::reportMonth)
                .containsExactly("2026-01", "2025-12", "2025-11");
        assertThat(month.totalOutpatientVisits()).isEqualTo(4);
        assertThat(month.emergencyVisits()).isEqualTo(1);
        assertThat(month.nonEmergencyVisits()).isEqualTo(1);
        assertThat(month.dispositions().dischargedHomeWithPrescription()).isEqualTo(1);
        assertThat(month.dispositions().transferredToAnotherHospital()).isEqualTo(1);
        assertThat(month.dispositions().unclassified()).isEqualTo(2);
        assertThat(month.totalInpatientAdmissions()).isEqualTo(1);
        assertThat(month.totalInpatientDischarges()).isEqualTo(1);
        assertThat(month.averageLengthOfStayDays()).isEqualTo(10.0);
        assertThat(month.bedOccupancyRate()).isEqualTo(16.13);
        assertThat(month.bedMaintenanceEvents()).isEqualTo(1);
        assertThat(month.topDiseases()).singleElement()
                .satisfies(item -> assertThat(item.icd10Code()).isEqualTo("J00"))
                .satisfies(item -> assertThat(item.caseCount()).isEqualTo(2));
        assertThat(month.totalLockedPrescriptions()).isEqualTo(1);
        assertThat(month.safetyOverrideCount()).isEqualTo(1);
    }

    private void visit(String patientId, String at, String acuity, String disposition, String doctorId) {
        Integer priority = "EMERGENCY".equals(acuity) ? 1 : ("NON_EMERGENCY".equals(acuity) ? 2 : null);
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, department_code, "
                + "exam_date_time, chief_complaint, status, is_locked, completion_time, locked_at, "
                + "acuity_category, priority_level, disposition) "
                + "VALUES (?, ?, ?, ?, ?, CAST(? AS timestamptz), 'cough', 'COMPLETED', TRUE, "
                + "CAST(? AS timestamptz), CAST(? AS timestamptz), ?, ?, ?)",
                "enc_" + UUID.randomUUID(), patientId, "rec_" + patientId,
                doctorId == null ? fixture.staff("DOCTOR")[1] : doctorId,
                ward, at, at, at, acuity, priority, disposition);
    }

    private void lockedPrescription(String patientId, String doctorId, String at) {
        String encounter = fixture.openEncounter(patientId, doctorId);
        String prescription = fixture.prescription(encounter, doctorId, "DT-26-0001", "LOCKED", at, null);
        jdbc.update("INSERT INTO medication_safety_check (check_id, prescription_id, doctor_id, "
                + "evaluation_date_time, system_decision, clinical_justification, warning_list_json) "
                + "VALUES (?, ?, ?, CAST(? AS timestamptz), 'WARNING', 'Monitor the patient closely', "
                + "CAST(? AS jsonb))",
                "chk_" + UUID.randomUUID(), prescription, doctorId, at,
                "[{\"warningType\":\"INTERACTION\",\"severity\":\"MODERATE\",\"title\":\"t\",\"message\":\"m\"}]");
    }
}
