package com.hpms.integration.monitoring;

import java.util.Objects;
import java.util.LinkedHashMap;
import java.util.HashMap;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.VitalParameterResultRepository;
import com.hpms.service.monitoring.EvaluationOutcome;
import com.hpms.service.monitoring.EvaluationOutcome.Disposition;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.monitoring.VitalSignsEvaluator;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.support.InpatientFixture;
import com.hpms.support.InpatientFixture.Admission;
import com.hpms.support.MonitoringConfigFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-REC-05.2.a/b and 05.4.a/b/c end to end: a sheet is posted, evaluated on commit, and the alerts, parameter levels
 * and cooldown it leaves are read back from real PostgreSQL and Redis. The test profile makes the save wait for the
 * evaluation, so an alert exists as soon as the response is back.
 */
class VitalSignsEvaluationIntegrationTest extends AbstractIntegrationTest {

    private static final String VITALS = "/api/v1/monitoring/vitals";
    private static final String NORMAL = "\"pulseRate\":80,\"temperature\":37.0,\"systolicBp\":120,\"diastolicBp\":80,"
            + "\"respiratoryRate\":16,\"spo2\":97";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private MonitoringConfigProvider config;
    @Autowired private VitalSignsEvaluator evaluator;
    @Autowired private MedicalAlertParameterRepository alertParameters;
    @Autowired private VitalParameterResultRepository results;

    private InpatientFixture fixture;
    private String token;
    private Admission patient;
    private final Instant base = Instant.now().minus(120, ChronoUnit.MINUTES);

    @BeforeEach
    void setUp() {
        fixture = new InpatientFixture(jdbc);
        MonitoringConfigFixture.seed(jdbc);
        config.refresh();
        String[] nurse = fixture.staff("NURSE");
        token = jwtTokenService.issueAccessToken(nurse[0], "NURSE", "ses_" + UUID.randomUUID(),
                List.of(InpatientFixture.WARD));
        patient = fixture.admit("UNDER_TREATMENT");
    }

    /** Posts a sheet measured {@code minute} minutes after the base time, with the values given over a normal sheet. */
    private String chart(int minute, Map<String, Object> overrides) throws Exception {
        return chart(patient, minute, overrides);
    }

    private String chart(Admission admission, int minute, Map<String, Object> overrides) throws Exception {
        Map<String, Object> values = new LinkedHashMap<>(Map.of("pulseRate", 80, "temperature", 37.0,
                "systolicBp", 120, "diastolicBp", 80, "respiratoryRate", 16, "spo2", 97));
        values.putAll(overrides);
        values.values().removeIf(Objects::isNull);
        StringBuilder body = new StringBuilder("{\"inpatientId\":\"" + admission.inpatientId()
                + "\",\"measuredAt\":\"" + base.plus(minute, ChronoUnit.MINUTES) + "\"");
        values.forEach((name, value) -> body.append(",\"").append(name).append("\":").append(value));
        body.append("}");
        var result = mockMvc.perform(post(VITALS).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isCreated()).andReturn();
        String json = result.getResponse().getContentAsString();
        int start = json.indexOf("\"vitalsId\":\"") + 12;
        return json.substring(start, json.indexOf('"', start));
    }

    private List<Map<String, Object>> alerts(Admission admission) {
        return jdbc.queryForList("SELECT * FROM medical_alert WHERE inpatient_id = ? ORDER BY detected_time, alert_id",
                admission.inpatientId());
    }

    private List<String> alertedParameters(String alertId) {
        return jdbc.queryForList("SELECT parameter_name || ':' || threshold_level || ':' || measured_value "
                + "FROM medical_alert_parameter WHERE alert_id = ? ORDER BY parameter_name", String.class, alertId);
    }

    private Map<String, Object> only(List<Map<String, Object>> list) {
        assertThat(list).hasSize(1);
        return list.getFirst();
    }

    private void expireCooldowns(Admission admission) {
        Set<String> keys = redis.keys("hpms:alert-cooldown:" + admission.inpatientId() + ":*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    @Test
    @DisplayName("A stable sheet should store the six levels, raise nothing and take no cooldown")
    void stableSheet() throws Exception {
        String vitalsId = chart(0, Map.of());

        assertThat(alerts(patient)).isEmpty();
        assertThat(jdbc.queryForList("SELECT threshold_level FROM vital_parameter_result WHERE vitals_id = ?",
                String.class, vitalsId)).hasSize(6).containsOnly("NORMAL");
        assertThat(redis.keys("hpms:alert-cooldown:*")).isEmpty();
    }

    @Test
    @DisplayName("R1: one Red parameter should raise a red alert with a CB-YY-xxxx code, the ward and the bed")
    void redAlert() throws Exception {
        String vitalsId = chart(0, Map.of("spo2", 90));

        Map<String, Object> alert = only(alerts(patient));
        assertThat(alert.get("severity")).isEqualTo("RED");
        assertThat((String) alert.get("alert_code")).matches("CB-\\d{2}-0001");
        assertThat(alert.get("vitals_id")).isEqualTo(vitalsId);
        assertThat(alert.get("department_code")).isEqualTo(InpatientFixture.WARD);
        assertThat(alert.get("processing_status")).isEqualTo("TRIGGERED");
        assertThat((String) alert.get("patient_location")).startsWith("302/bed_");
        assertThat(alertedParameters((String) alert.get("alert_id"))).containsExactly("SPO2:RED:90");
    }

    @Test
    @DisplayName("The alert should be audited as created by the system, without the measured values")
    void alertIsAudited() throws Exception {
        chart(0, Map.of("spo2", 90));

        List<Map<String, Object>> audits = jdbc.queryForList("SELECT actor_id, change_diff::text AS diff "
                + "FROM system_audit_log WHERE action_type = 'ADD' AND data_entity = 'medical_alert'");
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().get("actor_id")).isNull();
        assertThat((String) audits.getFirst().get("diff")).contains("RED", "CB-");
        // only these fields: no measured value (a value such as 90 could also match part of a generated id)
        assertThat(jdbc.queryForList("SELECT jsonb_object_keys(change_diff) FROM system_audit_log "
                + "WHERE action_type = 'ADD' AND data_entity = 'medical_alert'", String.class))
                .containsExactlyInAnyOrder("alertCode", "severity", "vitalsId");
    }

    @Test
    @DisplayName("Every parameter should keep its level, a Missing one as MISSING and not as normal")
    void levelsAreStoredForEveryParameter() throws Exception {
        String partial = postRaw(patient, 0, "\"spo2\":93");

        Map<String, String> levels = new HashMap<>();
        jdbc.queryForList("SELECT parameter_name, threshold_level FROM vital_parameter_result WHERE vitals_id = ?", partial)
                .forEach(row -> levels.put((String) row.get("parameter_name"), (String) row.get("threshold_level")));
        assertThat(levels).containsEntry("SPO2", "YELLOW").containsEntry("PULSE_RATE", "MISSING")
                .containsEntry("TEMPERATURE", "MISSING").hasSize(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_parameter_result WHERE vitals_id = ? "
                + "AND measured_value IS NULL", Integer.class, partial)).isEqualTo(5);
    }

    private String postRaw(Admission admission, int minute, String values) throws Exception {
        String body = "{\"inpatientId\":\"" + admission.inpatientId() + "\",\"measuredAt\":\""
                + base.plus(minute, ChronoUnit.MINUTES) + "\"," + values + "}";
        String json = mockMvc.perform(post(VITALS).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int start = json.indexOf("\"vitalsId\":\"") + 12;
        return json.substring(start, json.indexOf('"', start));
    }

    @Test
    @DisplayName("A sheet with one value, normal, is not stable and not an alert: the rest is Missing")
    void partialNormalSheetRaisesNothing() throws Exception {
        postRaw(patient, 0, "\"spo2\":97");

        assertThat(alerts(patient)).isEmpty();
    }

    @Test
    @DisplayName("R2: two Yellow parameters should raise one yellow alert with both; one Yellow alone raises nothing")
    void yellowAlert() throws Exception {
        chart(0, Map.of("spo2", 92));
        assertThat(alerts(patient)).isEmpty();

        chart(5, Map.of("spo2", 92, "respiratoryRate", 22));

        Map<String, Object> alert = only(alerts(patient));
        assertThat(alert.get("severity")).isEqualTo("YELLOW");
        assertThat(alertedParameters((String) alert.get("alert_id")))
                .containsExactly("RESPIRATORY_RATE:YELLOW:22", "SPO2:YELLOW:92");
    }

    @Test
    @DisplayName("A Red sheet should list only its Red parameters, a Yellow beside them is not alerted")
    void redAlertListsOnlyRed() throws Exception {
        chart(0, Map.of("spo2", 90, "pulseRate", 105));

        assertThat(alertedParameters((String) only(alerts(patient)).get("alert_id"))).containsExactly("SPO2:RED:90");
    }

    @Test
    @DisplayName("Temperature should be stored with its decimal")
    void temperatureKeepsDecimal() throws Exception {
        chart(0, Map.of("temperature", 39.2));

        assertThat(alertedParameters((String) only(alerts(patient)).get("alert_id")))
                .containsExactly("TEMPERATURE:RED:39.2");
    }

    @Test
    @DisplayName("UC-REC-05.4.a: the same parameter at the same level should not alert again within the window")
    void sameParameterIsSuppressed() throws Exception {
        chart(0, Map.of("spo2", 90));
        chart(5, Map.of("spo2", 89));

        assertThat(alerts(patient)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_parameter_result WHERE threshold_level = 'RED'",
                Integer.class)).isEqualTo(2);
    }

    @Test
    @DisplayName("UC-REC-05.4.a: the window is per parameter, so another Red parameter still alerts, alone in its alert")
    void otherParameterStillAlerts() throws Exception {
        chart(0, Map.of("spo2", 90));
        chart(5, Map.of("spo2", 89, "pulseRate", 35));

        List<Map<String, Object>> alerts = alerts(patient);
        assertThat(alerts).hasSize(2);
        assertThat(alertedParameters((String) alerts.get(1).get("alert_id"))).containsExactly("PULSE_RATE:RED:35");
    }

    @Test
    @DisplayName("UC-REC-05.4.a: a new Yellow parameter should alert alone while the Yellow of the first one is suppressed")
    void newYellowParameterAlertsAlone() throws Exception {
        chart(0, Map.of("pulseRate", 105, "respiratoryRate", 22));
        chart(5, Map.of("pulseRate", 106, "respiratoryRate", 22, "spo2", 92));

        List<Map<String, Object>> alerts = alerts(patient);
        assertThat(alerts).hasSize(2);
        assertThat(alertedParameters((String) alerts.get(1).get("alert_id"))).containsExactly("SPO2:YELLOW:92");
    }

    @Test
    @DisplayName("UC-REC-05.4.b: Yellow getting worse to Red should bypass the cooldown")
    void yellowToRedBypassesCooldown() throws Exception {
        chart(0, Map.of("pulseRate", 105, "spo2", 92));
        chart(5, Map.of("pulseRate", 105, "spo2", 88));

        List<Map<String, Object>> alerts = alerts(patient);
        assertThat(alerts).hasSize(2);
        assertThat(alerts.get(1).get("severity")).isEqualTo("RED");
        assertThat(alertedParameters((String) alerts.get(1).get("alert_id"))).containsExactly("SPO2:RED:88");
    }

    @Test
    @DisplayName("Improving from Red to Yellow should stay silent for that parameter: the Red was already reported")
    void redToYellowIsSuppressed() throws Exception {
        chart(0, Map.of("pulseRate", 35, "respiratoryRate", 22));
        chart(5, Map.of("pulseRate", 45, "respiratoryRate", 22));

        // pulse is held back by its Red; the respiratory Yellow was never reported (the first sheet was a red alert)
        List<Map<String, Object>> alerts = alerts(patient);
        assertThat(alerts).hasSize(2);
        assertThat(alerts.get(0).get("severity")).isEqualTo("RED");
        assertThat(alerts.get(1).get("severity")).isEqualTo("YELLOW");
        assertThat(alertedParameters((String) alerts.get(1).get("alert_id")))
                .containsExactly("RESPIRATORY_RATE:YELLOW:22");
    }

    @Test
    @DisplayName("When every parameter of the verdict is held back, no alert is created at all")
    void everythingSuppressedCreatesNoAlert() throws Exception {
        chart(0, Map.of("pulseRate", 105, "respiratoryRate", 22));
        chart(5, Map.of("pulseRate", 35, "respiratoryRate", 22));
        chart(10, Map.of("pulseRate", 45, "respiratoryRate", 22));

        List<Map<String, Object>> alerts = alerts(patient);
        assertThat(alerts).hasSize(2);
        assertThat(alerts).extracting(alert -> alert.get("severity")).containsExactly("YELLOW", "RED");
    }

    @Test
    @DisplayName("UC-REC-05.4.c: back to normal resets the cooldown, so the next breach alerts at once")
    void normalisationResetsCooldown() throws Exception {
        chart(0, Map.of("spo2", 90));
        chart(5, Map.of());
        chart(8, Map.of("spo2", 90));

        assertThat(alerts(patient)).hasSize(2);
    }

    @Test
    @DisplayName("A parameter that is only missing should not reset its cooldown")
    void missingDoesNotReset() throws Exception {
        chart(0, Map.of("spo2", 90));
        postRaw(patient, 5, "\"pulseRate\":80");
        chart(8, Map.of("spo2", 90));

        assertThat(alerts(patient)).hasSize(1);
    }

    @Test
    @DisplayName("Once the cooldown has run out the same breach should alert again")
    void alertsAgainAfterTheWindow() throws Exception {
        chart(0, Map.of("spo2", 90));
        expireCooldowns(patient);
        chart(20, Map.of("spo2", 90));

        assertThat(alerts(patient)).hasSize(2);
    }

    @Test
    @DisplayName("The cooldown should belong to the inpatient: another patient with the same breach still alerts")
    void cooldownIsPerPatient() throws Exception {
        Admission other = fixture.admit("UNDER_TREATMENT");
        chart(0, Map.of("spo2", 90));
        chart(other, 0, Map.of("spo2", 90));

        assertThat(alerts(patient)).hasSize(1);
        assertThat(alerts(other)).hasSize(1);
    }

    @Test
    @DisplayName("A sheet measured before one already charted should keep its levels but raise nothing and change no cooldown")
    void backfilledSheetRaisesNothing() throws Exception {
        chart(10, Map.of());
        String late = chart(0, Map.of("spo2", 90));

        assertThat(alerts(patient)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_parameter_result WHERE vitals_id = ?",
                Integer.class, late)).isEqualTo(6);
        assertThat(redis.keys("hpms:alert-cooldown:*")).isEmpty();
        // so the next live Red alerts normally
        chart(15, Map.of("spo2", 90));
        assertThat(alerts(patient)).hasSize(1);
    }

    @Test
    @DisplayName("Without Redis a back-filled normal sheet should not count as a return to normal after the last alert")
    void backfilledNormalDoesNotLiftTheFallbackCooldown() throws Exception {
        chart(10, Map.of("spo2", 90));
        Instant lastAlert = alertParameters.lastAlertedSince(patient.inpatientId(), "SPO2", List.of("RED"), base);
        assertThat(lastAlert).isNotNull();

        // measured before the Red sheet, entered afterwards: evaluated now, but it is old news
        chart(5, Map.of());

        assertThat(results.existsLiveResultAfter(patient.inpatientId(), "SPO2", "NORMAL", lastAlert)).isFalse();
    }

    @Test
    @DisplayName("Evaluating a sheet twice should change nothing the second time")
    void evaluationIsIdempotent() throws Exception {
        String vitalsId = chart(0, Map.of("spo2", 90));

        EvaluationOutcome again = evaluator.evaluate(vitalsId);

        assertThat(again.disposition()).isEqualTo(Disposition.SKIPPED);
        assertThat(alerts(patient)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_parameter_result WHERE vitals_id = ?",
                Integer.class, vitalsId)).isEqualTo(6);
    }

    @Test
    @DisplayName("A voided sheet should not be evaluated")
    void voidedSheetIsSkipped() throws Exception {
        String vitalsId = chart(0, Map.of());
        jdbc.update("DELETE FROM vital_parameter_result WHERE vitals_id = ?", vitalsId);
        jdbc.update("UPDATE vital_signs_record SET voided_at = now(), voided_by = "
                + "(SELECT staff_id FROM medical_staff LIMIT 1), void_reason = 'wrong patient' WHERE vitals_id = ?", vitalsId);

        assertThat(evaluator.evaluate(vitalsId).disposition()).isEqualTo(Disposition.SKIPPED);
        assertThat(alerts(patient)).isEmpty();
    }

    @Test
    @DisplayName("Missing configuration should fail the evaluation, never silently skip the alert, and leave the sheet saved")
    void missingConfigurationIsReported() throws Exception {
        jdbc.update("DELETE FROM vital_threshold_config WHERE parameter_name = 'SPO2'");
        config.refresh();

        String vitalsId = chart(0, Map.of("spo2", 90));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_signs_record WHERE vitals_id = ?", Integer.class,
                vitalsId)).isEqualTo(1);
        assertThat(alerts(patient)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = 'SYSTEM_WARNING' "
                + "AND outcome = 'FAILURE' AND target_id = ?", Integer.class, vitalsId)).isEqualTo(1);
    }

    @Test
    @DisplayName("The thresholds should follow the database after a refresh")
    void thresholdsAreConfigurable() throws Exception {
        jdbc.update("UPDATE vital_threshold_config SET red_low_max = 95, yellow_low_max = 96 WHERE parameter_name = 'SPO2'");
        config.refresh();

        chart(0, Map.of("spo2", 94));

        assertThat(only(alerts(patient)).get("severity")).isEqualTo("RED");
    }
}
