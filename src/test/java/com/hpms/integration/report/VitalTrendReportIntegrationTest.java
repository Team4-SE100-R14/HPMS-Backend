package com.hpms.integration.report;

import com.hpms.dto.response.report.VitalTrendReportResponse;
import com.hpms.dto.response.report.VitalTrendReportResponse.Series;
import com.hpms.enums.VitalParameter;
import com.hpms.enums.VitalResolution;
import com.hpms.exception.AppException;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.report.VitalTrendReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** UC-REPORT-03 against a real PostgreSQL. */
class VitalTrendReportIntegrationTest extends AbstractIntegrationTest {

    private static final String PATIENT = "BN-26-0001";

    @Autowired private VitalTrendReportService service;
    @Autowired private JdbcTemplate jdbc;

    private ReportIntegrationFixture fixture;
    private String[] doctor; // userId, staffId

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
        doctor = fixture.staff("DOCTOR");
        fixture.patientWithCode(PATIENT, "MALE", "1960-01-01");
    }

    private String visitOf(String patient, String staffId, String at) {
        return fixture.diagnosedVisit(patient, at, null, staffId);
    }

    private static void assertCode(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("Measurements come oldest first, grouped by period, with the ones that raised an alert marked")
    void series() {
        String encounter = visitOf(PATIENT, doctor[1], "2026-01-05T03:00:00Z");
        String voidedHost = visitOf(PATIENT, doctor[1], "2026-01-06T03:00:00Z");
        fixture.sheet(encounter, "2026-02-10T03:00:00Z", 150, 80);
        String alerted = fixture.sheet(encounter, "2026-01-10T03:00:00Z", 180, null);
        fixture.sheet(encounter, "2026-04-02T03:00:00Z", 120, 70);
        fixture.alertOn(alerted);
        String voided = fixture.sheet(voidedHost, "2026-01-11T03:00:00Z", 250, 200);
        jdbc.update("UPDATE vital_signs_record SET voided_at = now(), voided_by = ?, void_reason = 'entry error' "
                + "WHERE vitals_id = ?", doctor[1], voided);

        VitalTrendReportResponse month = service.generate(PATIENT,
                List.of(VitalParameter.SYSTOLIC_BP, VitalParameter.PULSE_RATE), VitalResolution.MONTH, doctor[0]);

        Series systolic = month.series().get(0);
        assertThat(systolic.parameter()).isEqualTo(VitalParameter.SYSTOLIC_BP);
        assertThat(systolic.points()).extracting("value").containsExactly(180.0, 150.0, 120.0);
        assertThat(systolic.points()).extracting("alerted").containsExactly(true, false, false);
        assertThat(systolic.trendAvailable()).isTrue();
        assertThat(systolic.buckets()).extracting("period", "count", "alertedCount")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("2026-01", 1L, 1L),
                        org.assertj.core.groups.Tuple.tuple("2026-02", 1L, 0L),
                        org.assertj.core.groups.Tuple.tuple("2026-04", 1L, 0L));
        // the sheet that left the pulse out is not a pulse measurement; the voided sheet is ignored altogether
        assertThat(month.series().get(1).points()).extracting("value").containsExactly(80.0, 70.0);

        VitalTrendReportResponse quarter = service.generate(PATIENT, List.of(VitalParameter.SYSTOLIC_BP),
                VitalResolution.QUARTER, doctor[0]);
        assertThat(quarter.series().get(0).buckets()).extracting("period", "count", "average", "min", "max")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("2026-Q1", 2L, 165.0, 150.0, 180.0),
                        org.assertj.core.groups.Tuple.tuple("2026-Q2", 1L, 120.0, 120.0, 120.0));
        assertThat(service.generate(PATIENT, List.of(), VitalResolution.YEAR, doctor[0]).series()).hasSize(6);
    }

    @Test
    @DisplayName("Inpatient sheets belong to the history of the patient as well")
    void inpatientSheets() {
        fixture.department("DEP_INPATIENT", "INPATIENT");
        visitOf(PATIENT, doctor[1], "2026-01-05T03:00:00Z");
        String stay = fixture.admission(PATIENT, "DEP_INPATIENT", "2026-02-01T03:00:00Z", null);
        jdbc.update("INSERT INTO vital_signs_record (vitals_id, inpatient_id, measurement_context, recorded_date_time, "
                + "spo2, consciousness_level) VALUES ('vit_in', ?, 'INPATIENT', CAST('2026-02-02T03:00:00Z' AS "
                + "timestamptz), 95, 'A')", stay);

        Series spo2 = service.generate(PATIENT, List.of(VitalParameter.SPO2), VitalResolution.MONTH, doctor[0])
                .series().get(0);

        assertThat(spo2.points()).extracting("value").containsExactly(95.0);
    }

    @Test
    @DisplayName("Fewer than two measurements give the points and the minimum-readings message, no trend")
    void fewReadings() {
        String encounter = visitOf(PATIENT, doctor[1], "2026-01-05T03:00:00Z");
        fixture.sheet(encounter, "2026-01-10T03:00:00Z", 130, null);

        Series series = service.generate(PATIENT, List.of(VitalParameter.SYSTOLIC_BP), VitalResolution.MONTH,
                doctor[0]).series().get(0);

        assertThat(series.trendAvailable()).isFalse();
        assertThat(series.message()).isEqualTo("Minimum 2 readings required for trajectory visualization.");
        assertThat(series.points()).hasSize(1);
    }

    @Test
    @DisplayName("The reference range is the configured threshold set of the sign")
    void referenceRange() {
        jdbc.update("INSERT INTO vital_threshold_config (parameter_name, red_low_max, yellow_low_max, yellow_high_min, "
                + "red_high_min) VALUES ('SYSTOLIC_BP', 80, 90, 140, 180)");
        String encounter = visitOf(PATIENT, doctor[1], "2026-01-05T03:00:00Z");
        fixture.sheet(encounter, "2026-01-10T03:00:00Z", 130, 70);

        var range = service.generate(PATIENT, List.of(VitalParameter.SYSTOLIC_BP, VitalParameter.PULSE_RATE),
                VitalResolution.MONTH, doctor[0]).series();

        assertThat(range.get(0).referenceRange()).extracting("yellowLowMax", "yellowHighMin").containsExactly(90.0, 140.0);
        assertThat(range.get(1).referenceRange()).isNull();
    }

    @Test
    @DisplayName("Only a doctor who treated the patient may read the trend; a refusal is audited, a read is audited")
    void access() {
        String encounter = visitOf(PATIENT, doctor[1], "2026-01-05T03:00:00Z");
        fixture.sheet(encounter, "2026-01-10T03:00:00Z", 130, 70);
        String[] stranger = fixture.staff("DOCTOR");

        assertCode(() -> service.generate(PATIENT, List.of(), VitalResolution.MONTH, stranger[0]), "RPT_008");
        service.generate(PATIENT, List.of(), VitalResolution.MONTH, doctor[0]);

        assertThat(jdbc.queryForList("SELECT outcome FROM system_audit_log WHERE action_type = 'VIEW' AND "
                + "data_entity = 'health_record' AND target_id = ? ORDER BY action_timestamp", String.class, PATIENT))
                .containsExactly("FAILURE", "SUCCESS");
    }

    @Test
    @DisplayName("A bad code, a patient with no record and a patient with no measurement are refused")
    void refusals() {
        assertCode(() -> service.generate("BN-1", List.of(), VitalResolution.MONTH, doctor[0]), "RPT_005");
        assertCode(() -> service.generate("BN-26-9999", List.of(), VitalResolution.MONTH, doctor[0]), "RPT_006");
        visitOf(PATIENT, doctor[1], "2026-01-05T03:00:00Z");
        assertCode(() -> service.generate(PATIENT, List.of(), VitalResolution.MONTH, doctor[0]), "RPT_007");
    }
}
