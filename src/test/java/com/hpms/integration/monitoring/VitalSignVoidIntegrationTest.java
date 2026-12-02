package com.hpms.integration.monitoring;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.VitalParameterResultRepository;
import com.hpms.service.monitoring.EvaluationOutcome;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Voiding a wrongly charted sheet, end to end: the sheet is marked and audited, never edited or deleted; it disappears
 * from the history, the latest values and later evaluations; the alerts it raised stay open but are marked; the
 * cooldown it started ends only when no later alert owns it; the ward's screens are told. Also the ward scope of the
 * routes of UC-REC-05.1, which answer not found for a patient of another ward.
 */
class VitalSignVoidIntegrationTest extends AbstractIntegrationTest {

    private static final String WARD = InpatientFixture.WARD;
    private static final String OTHER_WARD = "DEP_OTHER_WARD";
    private static final String MONITORING = "/api/v1/monitoring";
    private static final String REASON = "Measured on the wrong patient";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private MonitoringConfigProvider config;
    @Autowired private MedicalAlertParameterRepository alertParameters;
    @Autowired private VitalParameterResultRepository results;
    @Autowired private VitalSignsEvaluator evaluator;
    @Autowired private PlatformTransactionManager transactionManager;

    private InpatientFixture fixture;
    private Admission patient;
    private Caller nurse;
    private final Instant base = Instant.now().minus(120, ChronoUnit.MINUTES);
    private int minute;

    private record Caller(String userId, String staffId, String token) {
    }

    @BeforeEach
    void setUp() {
        fixture = new InpatientFixture(jdbc);
        MonitoringConfigFixture.seed(jdbc);
        config.refresh();
        patient = fixture.admit("UNDER_TREATMENT");
        nurse = caller("NURSE", WARD);
    }

    private Caller caller(String role, String... wards) {
        String[] staff = fixture.staff(role);
        String token = jwtTokenService.issueAccessToken(staff[0], role, "ses_" + UUID.randomUUID(), List.of(wards));
        return new Caller(staff[0], staff[1], token);
    }

    /** Charts a sheet {@code atMinute} minutes after the base time and returns its id. */
    private String chartAt(Admission admission, int atMinute, Map<String, Object> overrides) throws Exception {
        Map<String, Object> values = new LinkedHashMap<>(Map.of("pulseRate", 80, "temperature", 37.0,
                "systolicBp", 120, "diastolicBp", 80, "respiratoryRate", 16, "spo2", 97));
        values.putAll(overrides);
        StringBuilder body = new StringBuilder("{\"inpatientId\":\"" + admission.inpatientId() + "\",\"measuredAt\":\""
                + base.plus(atMinute, ChronoUnit.MINUTES) + "\"");
        values.forEach((name, value) -> body.append(",\"").append(name).append("\":").append(value));
        String json = mockMvc.perform(post(MONITORING + "/vitals").header("Authorization", "Bearer " + nurse.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body.append("}").toString()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return field(json, "vitalsId");
    }

    private String chart(Map<String, Object> overrides) throws Exception {
        return chartAt(patient, minute++, overrides);
    }

    private static String field(String json, String name) {
        Matcher matcher = Pattern.compile("\"" + name + "\":\"([^\"]+)\"").matcher(json);
        assertThat(matcher.find()).as("field %s in %s", name, json).isTrue();
        return matcher.group(1);
    }

    private ResultActions voidSheet(Caller caller, String vitalsId, String reason) throws Exception {
        return mockMvc.perform(post(MONITORING + "/vitals/" + vitalsId + "/void")
                .header("Authorization", "Bearer " + caller.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}"));
    }

    private int alertCount() {
        return jdbc.queryForObject("SELECT count(*) FROM medical_alert WHERE inpatient_id = ?", Integer.class,
                patient.inpatientId());
    }

    private void expireCooldowns() {
        Set<String> keys = redis.keys("hpms:alert-cooldown:" + patient.inpatientId() + ":*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    // ---- the void itself ----

    @Test
    @DisplayName("A void should mark the sheet with who, when and why, keep its values, and be audited as CANCEL without values")
    void voidsTheSheet() throws Exception {
        String vitalsId = chart(Map.of("spo2", 96));
        Caller other = caller("DOCTOR", WARD);

        voidSheet(other, vitalsId, "  " + REASON + "  ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.voided").value(true))
                .andExpect(jsonPath("$.data.voidReason").value(REASON))
                .andExpect(jsonPath("$.data.voidedByStaffId").value(other.staffId()))
                .andExpect(jsonPath("$.data.spo2").value(96));

        assertThat(jdbc.queryForObject("SELECT void_reason FROM vital_signs_record WHERE vitals_id = ?", String.class,
                vitalsId)).isEqualTo(REASON);
        assertThat(jdbc.queryForObject("SELECT voided_by FROM vital_signs_record WHERE vitals_id = ?", String.class,
                vitalsId)).isEqualTo(other.staffId());
        assertThat(jdbc.queryForObject("SELECT spo2 FROM vital_signs_record WHERE vitals_id = ?", Integer.class,
                vitalsId)).isEqualTo(96);
        List<Map<String, Object>> audits = jdbc.queryForList("SELECT actor_id, change_diff::text AS diff "
                + "FROM system_audit_log WHERE action_type = 'CANCEL' AND data_entity = 'vital_signs_record' "
                + "AND target_id = ?", vitalsId);
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().get("actor_id")).isEqualTo(other.userId());
        assertThat((String) audits.getFirst().get("diff")).contains(REASON, "SH-");
        // only these fields: no measured value (a value such as 96 could also match part of a generated id)
        assertThat(jdbc.queryForList("SELECT jsonb_object_keys(change_diff) FROM system_audit_log WHERE action_type = 'CANCEL' "
                + "AND target_id = ?", String.class, vitalsId))
                .containsExactlyInAnyOrder("vitalsCode", "inpatientId", "reason", "alertCodes");
    }

    @Test
    @DisplayName("A sheet voided twice should answer 409 VIT_010 and keep the first void")
    void secondVoidIsRefused() throws Exception {
        String vitalsId = chart(Map.of());
        voidSheet(nurse, vitalsId, REASON).andExpect(status().isOk());

        voidSheet(caller("NURSE", WARD), vitalsId, "Another reason entirely")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VIT_010"));

        assertThat(jdbc.queryForObject("SELECT void_reason FROM vital_signs_record WHERE vitals_id = ?", String.class,
                vitalsId)).isEqualTo(REASON);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = 'CANCEL'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Callers pressing at the same moment should produce exactly one void and one audit entry")
    void concurrentVoids() throws Exception {
        String vitalsId = chart(Map.of());
        List<Caller> callers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            callers.add(caller(i % 2 == 0 ? "NURSE" : "DOCTOR", WARD));
        }

        List<Integer> statuses = inParallel(callers.size(), index ->
                voidSheet(callers.get(index), vitalsId, REASON).andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(200, 409);
        assertThat(statuses.stream().filter(code -> code == 200).count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = 'CANCEL'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("A reason that is empty, too short once trimmed, or longer than 255 characters should be refused")
    void reasonRules() throws Exception {
        String vitalsId = chart(Map.of());

        voidSheet(nurse, vitalsId, "   ").andExpect(status().isBadRequest());
        voidSheet(nurse, vitalsId, "  ab  ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_006"));
        voidSheet(nurse, vitalsId, "x".repeat(256)).andExpect(status().isBadRequest());
        mockMvc.perform(post(MONITORING + "/vitals/" + vitalsId + "/void")
                        .header("Authorization", "Bearer " + nurse.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT voided_at IS NULL FROM vital_signs_record WHERE vitals_id = ?",
                Boolean.class, vitalsId)).isTrue();
    }

    @Test
    @DisplayName("A void is limited to the wards of the caller: another ward, no ward and an unknown sheet are all 404")
    void voidIsScopedToTheWard() throws Exception {
        String vitalsId = chart(Map.of());

        voidSheet(caller("NURSE", OTHER_WARD), vitalsId, REASON).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("VIT_001"));
        voidSheet(caller("NURSE"), vitalsId, REASON).andExpect(status().isNotFound());
        voidSheet(nurse, "vit_unknown", REASON).andExpect(status().isNotFound());
        voidSheet(caller("RECEPTIONIST", WARD), vitalsId, REASON).andExpect(status().isForbidden());
        mockMvc.perform(post(MONITORING + "/vitals/" + vitalsId + "/void")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("SELECT voided_at IS NULL FROM vital_signs_record WHERE vitals_id = ?",
                Boolean.class, vitalsId)).isTrue();
    }

    @Test
    @DisplayName("A sheet of a patient who is no longer under treatment should not be voidable: 409 VIT_011")
    void dischargedPatientIsLocked() throws Exception {
        String vitalsId = chart(Map.of());
        jdbc.update("UPDATE inpatient_record SET status = 'DISCHARGED' WHERE inpatient_id = ?", patient.inpatientId());

        voidSheet(nurse, vitalsId, REASON).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VIT_011"));

        assertThat(jdbc.queryForObject("SELECT voided_at IS NULL FROM vital_signs_record WHERE vitals_id = ?",
                Boolean.class, vitalsId)).isTrue();
    }

    // ---- the history and the latest values ----

    @Test
    @DisplayName("The history should list sheets newest first, hide voided ones by default and show them on request")
    void history() throws Exception {
        String first = chart(Map.of("spo2", 95));
        String second = chart(Map.of("spo2", 96));
        String third = chart(Map.of("spo2", 97));
        voidSheet(nurse, second, REASON).andExpect(status().isOk());

        mockMvc.perform(get(MONITORING + "/inpatients/" + patient.inpatientId() + "/vitals")
                        .header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].vitalsId").value(third))
                .andExpect(jsonPath("$.data[1].vitalsId").value(first))
                .andExpect(jsonPath("$.pagination.totalElements").value(2));
        mockMvc.perform(get(MONITORING + "/inpatients/" + patient.inpatientId() + "/vitals")
                        .param("includeVoided", "true").header("Authorization", "Bearer " + nurse.token()))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[1].vitalsId").value(second))
                .andExpect(jsonPath("$.data[1].voided").value(true))
                .andExpect(jsonPath("$.data[0].voided").value(false));
    }

    @Test
    @DisplayName("The history should page, and stay readable after the patient was discharged")
    void historyPagesAndSurvivesDischarge() throws Exception {
        for (int i = 0; i < 5; i++) {
            chart(Map.of());
        }
        jdbc.update("UPDATE inpatient_record SET status = 'DISCHARGED' WHERE inpatient_id = ?", patient.inpatientId());

        mockMvc.perform(get(MONITORING + "/inpatients/" + patient.inpatientId() + "/vitals")
                        .param("size", "2").param("page", "2").header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.pagination.totalElements").value(5))
                .andExpect(jsonPath("$.pagination.hasNext").value(false));
    }

    @Test
    @DisplayName("The latest values of the form context should skip a voided sheet")
    void contextSkipsVoided() throws Exception {
        String older = chart(Map.of("spo2", 95));
        String newer = chart(Map.of("spo2", 96));
        voidSheet(nurse, newer, REASON).andExpect(status().isOk());

        mockMvc.perform(get(MONITORING + "/inpatients/" + patient.inpatientId() + "/vitals-context")
                        .header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestVitals.vitalsId").value(older));
    }

    // ---- UC-REC-05.1 routes are scoped to the ward too ----

    @Test
    @DisplayName("Charting, the form context and the history of a patient of another ward should all be 404")
    void phaseOneRoutesAreScopedToTheWard() throws Exception {
        Caller outsider = caller("NURSE", OTHER_WARD);
        String body = "{\"inpatientId\":\"" + patient.inpatientId() + "\",\"measuredAt\":\"" + base
                + "\",\"spo2\":97}";

        mockMvc.perform(post(MONITORING + "/vitals").header("Authorization", "Bearer " + outsider.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("VIT_006"));
        mockMvc.perform(get(MONITORING + "/inpatients/" + patient.inpatientId() + "/vitals-context")
                        .header("Authorization", "Bearer " + outsider.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("VIT_006"));
        mockMvc.perform(get(MONITORING + "/inpatients/" + patient.inpatientId() + "/vitals")
                        .header("Authorization", "Bearer " + outsider.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("VIT_006"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_signs_record", Integer.class)).isZero();
    }

    // ---- effects on evaluation and alerts ----

    @Test
    @DisplayName("A voided sheet should no longer count as the newest, so an older reading entered later is evaluated")
    void voidedSheetNoLongerBlocksALaterEntry() throws Exception {
        chartAt(patient, 0, Map.of());
        String newest = chartAt(patient, 10, Map.of());
        voidSheet(nurse, newest, REASON).andExpect(status().isOk());

        // measured between the two: it would have been a back-fill behind the voided sheet
        chartAt(patient, 5, Map.of("spo2", 88));

        assertThat(alertCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("An alert raised by a voided sheet should stay open and acknowledgeable, marked as resting on a voided sheet")
    void alertsAreNotRetractedButMarked() throws Exception {
        String vitalsId = chart(Map.of("spo2", 88));
        voidSheet(nurse, vitalsId, REASON).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT processing_status FROM medical_alert", String.class))
                .isEqualTo("TRIGGERED");
        mockMvc.perform(get(MONITORING + "/alerts/unacknowledged").header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].sourceVoided").value(true));
        String alertId = jdbc.queryForObject("SELECT alert_id FROM medical_alert", String.class);
        mockMvc.perform(post(MONITORING + "/alerts/" + alertId + "/acknowledge")
                        .header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.data.sourceVoided").value(true));
    }

    @Test
    @DisplayName("Alerts of sheets that were not voided should not be marked")
    void healthyAlertsAreNotMarked() throws Exception {
        chart(Map.of("spo2", 88));

        mockMvc.perform(get(MONITORING + "/alerts/unacknowledged").header("Authorization", "Bearer " + nurse.token()))
                .andExpect(jsonPath("$.data[0].sourceVoided").value(false));
    }

    // ---- the cooldown ----

    @Test
    @DisplayName("Voiding the sheet that raised an alert should end its cooldown, so measuring again alerts again")
    void voidEndsTheCooldownOfItsAlert() throws Exception {
        String wrong = chart(Map.of("spo2", 88));
        assertThat(alertCount()).isEqualTo(1);

        voidSheet(nurse, wrong, REASON).andExpect(status().isOk());
        chart(Map.of("spo2", 88));

        assertThat(alertCount()).as("the real reading is not held back by the wrong one").isEqualTo(2);
    }

    @Test
    @DisplayName("Without a void the same reading should stay held back (control for the test above)")
    void withoutVoidTheCooldownHolds() throws Exception {
        chart(Map.of("spo2", 88));
        chart(Map.of("spo2", 88));

        assertThat(alertCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Voiding an older alerting sheet should keep the cooldown that now belongs to a newer alert")
    void voidKeepsTheCooldownOfANewerAlert() throws Exception {
        String older = chart(Map.of("spo2", 88));
        expireCooldowns();
        chart(Map.of("spo2", 87));
        assertThat(alertCount()).isEqualTo(2);

        voidSheet(nurse, older, REASON).andExpect(status().isOk());
        chart(Map.of("spo2", 86));

        assertThat(alertCount()).as("the second alert still holds the cooldown").isEqualTo(2);
    }

    @Test
    @DisplayName("Voiding a sheet that raised no alert should leave the cooldown of an earlier alert alone")
    void voidOfASilentSheetKeepsTheCooldown() throws Exception {
        chart(Map.of("spo2", 88));
        String suppressed = chart(Map.of("spo2", 87));
        assertThat(alertCount()).isEqualTo(1);

        voidSheet(nurse, suppressed, REASON).andExpect(status().isOk());
        chart(Map.of("spo2", 86));

        assertThat(alertCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Without Redis the fallback should ignore alerts and normal results of voided sheets")
    void fallbackIgnoresVoidedSheets() throws Exception {
        String wrong = chart(Map.of("spo2", 88));
        Instant since = Instant.now().minus(Duration.ofMinutes(15));
        assertThat(alertParameters.lastAlertedSince(patient.inpatientId(), "SPO2", List.of("RED"), since)).isNotNull();

        voidSheet(nurse, wrong, REASON).andExpect(status().isOk());

        assertThat(alertParameters.lastAlertedSince(patient.inpatientId(), "SPO2", List.of("RED"), since)).isNull();
    }

    @Test
    @DisplayName("A normal result of a voided sheet should not count as a return to normal in the fallback")
    void voidedNormalResultDoesNotCount() throws Exception {
        // the cooldown fallback looks at the time of measurement, which for these sheets is counted from the base time
        Instant before = base.minus(Duration.ofMinutes(1));
        String normal = chart(Map.of());
        assertThat(results.existsLiveResultAfter(patient.inpatientId(), "SPO2", "NORMAL", before)).isTrue();

        voidSheet(nurse, normal, REASON).andExpect(status().isOk());

        assertThat(results.existsLiveResultAfter(patient.inpatientId(), "SPO2", "NORMAL", before)).isFalse();
    }

    // ---- a void that meets an evaluation still running ----

    /** Waits until a database session is blocked on a lock while running a statement that mentions the table. */
    private void awaitBlockedOn(String table) throws InterruptedException {
        for (int attempt = 0; attempt < 100; attempt++) {
            Integer waiting = jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                    + "AND query ILIKE ? AND pid <> pg_backend_pid()", Integer.class, "%" + table + "%");
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no session got blocked on " + table);
    }

    @Test
    @DisplayName("A void that arrives while the sheet is being evaluated should wait for it and then find, and report, the alert it raised")
    void voidWaitsForTheEvaluationInFlight() throws Exception {
        String sheet = chart(Map.of("spo2", 90));
        // take the sheet back to "saved, not yet evaluated": no results, no alert, no cooldown
        jdbc.update("DELETE FROM medical_alert_parameter");
        jdbc.update("DELETE FROM medical_alert");
        jdbc.update("DELETE FROM vital_parameter_result WHERE vitals_id = ?", sheet);
        Set<String> cooldowns = redis.keys("hpms:alert-cooldown:*");
        if (cooldowns != null && !cooldowns.isEmpty()) {
            redis.delete(cooldowns);
        }

        ExecutorService pool = Executors.newFixedThreadPool(3);
        CountDownLatch patientLocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            // someone holds the patient's row, so an evaluation stops there, having already locked the sheet
            Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                jdbc.queryForList("SELECT inpatient_id FROM inpatient_record WHERE inpatient_id = ? FOR UPDATE",
                        patient.inpatientId());
                patientLocked.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(patientLocked.await(5, TimeUnit.SECONDS)).isTrue();
            Future<?> evaluation = pool.submit(() -> evaluator.evaluate(sheet));
            awaitBlockedOn("inpatient_record");

            // the nurse voids the sheet now: it must queue behind the evaluation, not slip in front of it
            Future<MvcResult> voiding = pool.submit(() -> voidSheet(nurse, sheet, REASON).andReturn());
            awaitBlockedOn("vital_signs_record");
            assertThat(voiding.isDone()).isFalse();

            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            evaluation.get(10, TimeUnit.SECONDS);
            assertThat(voiding.get(10, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(200);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }

        // the evaluation committed its alert first, so the void saw it: it is audited and marked, not missed
        List<String> alertCodes = jdbc.queryForList("SELECT alert_code FROM medical_alert WHERE vitals_id = ?",
                String.class, sheet);
        assertThat(alertCodes).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT change_diff::text FROM system_audit_log WHERE action_type = 'CANCEL' "
                + "AND data_entity = 'vital_signs_record'", String.class)).contains(alertCodes.getFirst());
    }

    @Test
    @DisplayName("An evaluation that starts after the sheet was voided should store nothing and raise no alert")
    void evaluationSkipsAVoidedSheet() throws Exception {
        String sheet = chart(Map.of("spo2", 90));
        voidSheet(nurse, sheet, REASON).andExpect(status().isOk());
        jdbc.update("DELETE FROM medical_alert_parameter");
        jdbc.update("DELETE FROM medical_alert");
        jdbc.update("DELETE FROM vital_parameter_result WHERE vitals_id = ?", sheet);

        var outcome = evaluator.evaluate(sheet);

        assertThat(outcome.disposition()).isEqualTo(EvaluationOutcome.Disposition.SKIPPED);
        assertThat(alertCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_parameter_result WHERE vitals_id = ?",
                Integer.class, sheet)).isZero();
    }

    // ---- the ward's screens ----

    private MvcResult open(Caller caller) throws Exception {
        return mockMvc.perform(get(MONITORING + "/alerts/stream").header("Authorization", "Bearer " + caller.token()))
                .andExpect(request().asyncStarted()).andReturn();
    }

    private static int count(String content, String event) {
        return content.split("event:" + event + "\\R", -1).length - 1;
    }

    @Test
    @DisplayName("A void should tell the ward: the alerts it affects and the values to fall back to")
    void voidIsBroadcast() throws Exception {
        String older = chart(Map.of("spo2", 95));
        String wrong = chart(Map.of("spo2", 88));
        String alertId = jdbc.queryForObject("SELECT alert_id FROM medical_alert", String.class);
        MvcResult stream = open(nurse);

        voidSheet(nurse, wrong, REASON).andExpect(status().isOk());

        String frames = stream.getResponse().getContentAsString();
        assertThat(count(frames, "VITALS_VOIDED")).isEqualTo(1);
        assertThat(frames).contains("\"vitalsId\":\"" + wrong + "\"", alertId, "\"current\":{\"vitalsId\":\"" + older
                + "\"", "\"parameter\":\"SPO2\",\"value\":\"95\"");
        assertThat(frames).as("no id: not kept for replay").doesNotContain("\nid:");
    }

    @Test
    @DisplayName("Voiding the only sheet should tell the ward that no valid values are left")
    void voidOfTheOnlySheet() throws Exception {
        String only = chart(Map.of());
        MvcResult stream = open(nurse);

        voidSheet(nurse, only, REASON).andExpect(status().isOk());

        assertThat(stream.getResponse().getContentAsString()).contains("\"current\":null");
    }

    @Test
    @DisplayName("Voiding an older sheet should leave the bed showing the newest valid one")
    void voidOfAnOlderSheet() throws Exception {
        String older = chart(Map.of("spo2", 95));
        String newest = chart(Map.of("spo2", 96));
        MvcResult stream = open(nurse);

        voidSheet(nurse, older, REASON).andExpect(status().isOk());

        assertThat(stream.getResponse().getContentAsString()).contains("\"current\":{\"vitalsId\":\"" + newest + "\"");
    }

    @Test
    @DisplayName("Another ward should not hear of the void")
    void voidStaysInTheWard() throws Exception {
        String vitalsId = chart(Map.of());
        MvcResult outsider = open(caller("NURSE", OTHER_WARD));

        voidSheet(nurse, vitalsId, REASON).andExpect(status().isOk());

        assertThat(count(outsider.getResponse().getContentAsString(), "VITALS_VOIDED")).isZero();
    }

    private static <T> List<T> inParallel(int count, IndexedCall<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch ready = new CountDownLatch(count);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(pool.submit((Callable<T>) () -> {
                    ready.countDown();
                    go.await();
                    return call.call(index);
                }));
            }
            ready.await();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface IndexedCall<T> {
        T call(int index) throws Exception;
    }
}
