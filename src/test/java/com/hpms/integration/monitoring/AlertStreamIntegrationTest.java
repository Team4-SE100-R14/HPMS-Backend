package com.hpms.integration.monitoring;

import org.springframework.data.redis.core.StringRedisTemplate;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.support.InpatientFixture;
import com.hpms.support.InpatientFixture.Admission;
import com.hpms.support.MonitoringConfigFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-REC-05.3.a to 05.3.d end to end: a sheet is charted, its alert comes out of a real stream with the id from the
 * shared counter, a reconnecting client is replayed what it missed or told to resynchronise, and an alert can be taken
 * over exactly once. Real PostgreSQL and Redis; the test profile makes saving wait for the evaluation and its broadcast.
 */
class AlertStreamIntegrationTest extends AbstractIntegrationTest {

    private static final String WARD = InpatientFixture.WARD;
    private static final String OTHER_WARD = "DEP_OTHER_WARD";
    private static final String STREAM = "/api/v1/monitoring/alerts/stream";
    private static final Pattern EVENT_ID = Pattern.compile("(?m)^id:(\\d+)$");

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MonitoringConfigProvider config;

    private InpatientFixture fixture;
    private Admission patient;
    private Caller charter;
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
        charter = caller("NURSE", WARD);
    }

    private Caller caller(String role, String... wards) {
        String[] staff = fixture.staff(role);
        String token = jwtTokenService.issueAccessToken(staff[0], role, "ses_" + UUID.randomUUID(), List.of(wards));
        return new Caller(staff[0], staff[1], token);
    }

    private MvcResult open(Caller caller, String lastEventId) throws Exception {
        var request = get(STREAM).header("Authorization", "Bearer " + caller.token());
        if (lastEventId != null) {
            request = request.header("Last-Event-ID", lastEventId);
        }
        return mockMvc.perform(request).andExpect(request().asyncStarted()).andReturn();
    }

    /** Charts the next sheet of the patient (one minute after the last), with these values over a normal sheet. */
    private void chart(Admission admission, Map<String, Object> overrides) throws Exception {
        Map<String, Object> values = new LinkedHashMap<>(Map.of("pulseRate", 80, "temperature", 37.0,
                "systolicBp", 120, "diastolicBp", 80, "respiratoryRate", 16, "spo2", 97));
        values.putAll(overrides);
        StringBuilder body = new StringBuilder("{\"inpatientId\":\"" + admission.inpatientId() + "\",\"measuredAt\":\""
                + base.plus(minute++, ChronoUnit.MINUTES) + "\"");
        values.forEach((name, value) -> body.append(",\"").append(name).append("\":").append(value));
        mockMvc.perform(post("/api/v1/monitoring/vitals").header("Authorization", "Bearer " + charter.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body.append("}").toString()))
                .andExpect(status().isCreated());
    }

    private void chart(Map<String, Object> overrides) throws Exception {
        chart(patient, overrides);
    }

    private static String content(MvcResult stream) throws Exception {
        return stream.getResponse().getContentAsString();
    }

    private static List<Long> ids(String content) {
        List<Long> ids = new ArrayList<>();
        Matcher matcher = EVENT_ID.matcher(content);
        while (matcher.find()) {
            ids.add(Long.parseLong(matcher.group(1)));
        }
        return ids;
    }

    private static int count(String content, String event) {
        return content.split("event:" + event + "\\R", -1).length - 1;
    }

    private String alertId(Admission admission, int index) {
        return jdbc.queryForList("SELECT alert_id FROM medical_alert WHERE inpatient_id = ? ORDER BY detected_time, "
                + "alert_id", String.class, admission.inpatientId()).get(index);
    }

    // ---- UC-REC-05.3.a: broadcast ----

    @Test
    @DisplayName("A red alert should reach the ward's stream with id 1, the patient, the bed and the breaching value")
    void redAlertIsBroadcast() throws Exception {
        MvcResult stream = open(charter, null);

        chart(Map.of("spo2", 88));

        String frames = content(stream);
        assertThat(ids(frames)).containsExactly(1L);
        assertThat(count(frames, "CLINICAL_ALERT")).isEqualTo(1);
        assertThat(frames).contains("\"severity\":\"RED\"", "\"patientName\":\"Tran Van B\"", "\"bed\":\"bed_",
                "\"room\":\"302\"", "\"department\":\"" + WARD + "\"", "\"raisesPriority\":true",
                "\"parameter\":\"SPO2\"", "\"value\":\"88\"", "\"patientCode\":\"BN-26-");
        assertThat(jdbc.queryForObject("SELECT event_sequence FROM medical_alert", Long.class)).isEqualTo(1L);
    }

    @Test
    @DisplayName("The frames should name the patient but carry no phone, identity number or address")
    void framesCarryNoIdentityNumbers() throws Exception {
        MvcResult stream = open(charter, null);

        chart(Map.of("spo2", 88));

        // the fixture stores its encrypted contact values as enc_..., and the address as a plain test street
        assertThat(content(stream)).doesNotContain("enc_", "phone", "citizen", "address", "Street");
    }

    @Test
    @DisplayName("Every valid sheet should refresh the bed silently: values and levels, with no id and no banner")
    void everySheetUpdatesTheBed() throws Exception {
        MvcResult stream = open(charter, null);

        chart(Map.of());

        String frames = content(stream);
        assertThat(count(frames, "VITALS_UPDATED")).isEqualTo(1);
        assertThat(count(frames, "CLINICAL_ALERT")).isZero();
        assertThat(ids(frames)).isEmpty();
        assertThat(frames).contains("\"measuredAt\"", "\"readings\"");
    }

    @Test
    @DisplayName("A parameter held back by the cooldown should be named in the silent update and open no banner")
    void suppressedIsSilent() throws Exception {
        chart(Map.of("spo2", 88));
        MvcResult stream = open(charter, null);

        chart(Map.of("spo2", 87));

        String frames = content(stream);
        assertThat(count(frames, "CLINICAL_ALERT")).isZero();
        assertThat(frames).contains("\"suppressed\":[\"SPO2\"]");
    }

    @Test
    @DisplayName("A ward should only hear its own patients")
    void wardsAreIsolated() throws Exception {
        MvcResult otherWard = open(caller("NURSE", OTHER_WARD), null);
        MvcResult bothWards = open(caller("DOCTOR", OTHER_WARD, WARD), null);

        chart(Map.of("spo2", 88));

        assertThat(count(content(otherWard), "CLINICAL_ALERT")).isZero();
        assertThat(count(content(otherWard), "VITALS_UPDATED")).isZero();
        assertThat(count(content(bothWards), "CLINICAL_ALERT")).isEqualTo(1);
    }

    @Test
    @DisplayName("Event ids should keep counting across alerts and wards, from one counter")
    void idsCountUp() throws Exception {
        Admission second = fixture.admit("UNDER_TREATMENT");
        MvcResult stream = open(charter, null);

        chart(patient, Map.of("spo2", 88));
        chart(second, Map.of("pulseRate", 35));
        chart(patient, Map.of("pulseRate", 35));

        assertThat(ids(content(stream))).containsExactly(1L, 2L, 3L);
    }

    // ---- UC-REC-05.3.d: reconnection ----

    @Test
    @DisplayName("A client that reconnects with Last-Event-ID should get exactly the alerts after it, in order")
    void replaysTheMissedAlerts() throws Exception {
        chart(Map.of("spo2", 88));
        chart(Map.of("spo2", 88, "pulseRate", 35));
        chart(Map.of("spo2", 88, "pulseRate", 35, "respiratoryRate", 30));

        MvcResult stream = open(charter, "1");

        String frames = content(stream);
        assertThat(ids(frames)).containsExactly(2L, 3L);
        assertThat(frames).doesNotContain("event:RESYNC");
    }

    @Test
    @DisplayName("Replay followed by live alerts should deliver every alert once, none twice")
    void replayThenLiveHasNoDuplicates() throws Exception {
        chart(Map.of("spo2", 88));
        chart(Map.of("spo2", 88, "pulseRate", 35));

        MvcResult stream = open(charter, "1");
        chart(Map.of("spo2", 88, "pulseRate", 35, "respiratoryRate", 30));

        assertThat(ids(content(stream))).containsExactly(2L, 3L);
    }

    @Test
    @DisplayName("A replay should only contain the wards of the token")
    void replayIsPerWard() throws Exception {
        chart(Map.of("spo2", 88));
        chart(Map.of("spo2", 88, "pulseRate", 35));

        MvcResult stream = open(caller("NURSE", OTHER_WARD), "1");

        assertThat(count(content(stream), "CLINICAL_ALERT")).isZero();
    }

    @Test
    @DisplayName("An id ahead of the counter should be answered with RESYNC and no alerts")
    void idAheadOfTheCounterResyncs() throws Exception {
        chart(Map.of("spo2", 88));

        String frames = content(open(charter, "999"));

        assertThat(count(frames, "RESYNC")).isEqualTo(1);
        assertThat(count(frames, "CLINICAL_ALERT")).isZero();
    }

    @Test
    @DisplayName("An id whose alert is older than the replay window should replay what is buffered and ask for RESYNC")
    void oldIdResyncs() throws Exception {
        chart(Map.of("spo2", 88));
        chart(Map.of("spo2", 88, "pulseRate", 35));
        jdbc.update("UPDATE medical_alert SET detected_time = now() - interval '10 minutes' WHERE event_sequence = 1");

        String frames = content(open(charter, "1"));

        assertThat(ids(frames)).containsExactly(2L);
        assertThat(count(frames, "RESYNC")).isEqualTo(1);
    }

    @Test
    @DisplayName("After Redis lost its data the counter should resume above the highest id in the database")
    void counterSurvivesRedisLoss() throws Exception {
        chart(Map.of("spo2", 88));
        jdbc.update("UPDATE medical_alert SET event_sequence = 40");
        redisFlush();

        MvcResult stream = open(charter, null);
        chart(Map.of("spo2", 88, "pulseRate", 35));

        assertThat(ids(content(stream))).containsExactly(41L);
    }

    @Autowired private StringRedisTemplate redis;

    private void redisFlush() {
        var keys = redis.keys("hpms:*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    // ---- the alert desk ----

    @Test
    @DisplayName("The unacknowledged alerts should list the ward's open alerts newest first, with the patient and parameters")
    void unacknowledgedList() throws Exception {
        chart(Map.of("spo2", 88));
        chart(Map.of("spo2", 88, "pulseRate", 35));
        Admission elsewhere = fixture.admit("UNDER_TREATMENT");
        jdbc.update("INSERT INTO department (department_code, department_name, department_type) "
                + "VALUES (?, 'Other Ward', 'INPATIENT') ON CONFLICT DO NOTHING", OTHER_WARD);
        jdbc.update("UPDATE bed SET department_code = ? WHERE bed_id = (SELECT current_bed_id FROM inpatient_record "
                + "WHERE inpatient_id = ?)", OTHER_WARD, elsewhere.inpatientId());
        charter = caller("NURSE", WARD, OTHER_WARD); // charting a patient of the other ward needs that ward too
        chart(elsewhere, Map.of("spo2", 80));

        mockMvc.perform(get("/api/v1/monitoring/alerts/unacknowledged")
                        .header("Authorization", "Bearer " + caller("NURSE", WARD).token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].parameters[0].parameter").value("PULSE_RATE"))
                .andExpect(jsonPath("$.data[0].patientName").value("Tran Van B"))
                .andExpect(jsonPath("$.data[0].status").value("TRIGGERED"))
                .andExpect(jsonPath("$.data[1].parameters[0].parameter").value("SPO2"));
    }

    @Test
    @DisplayName("A caller without a ward should see no alerts")
    void noWardNoAlerts() throws Exception {
        chart(Map.of("spo2", 88));

        mockMvc.perform(get("/api/v1/monitoring/alerts/unacknowledged")
                        .header("Authorization", "Bearer " + caller("NURSE").token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    private ResultActions acknowledge(Caller caller, String alertId) throws Exception {
        return mockMvc.perform(post("/api/v1/monitoring/alerts/" + alertId + "/acknowledge")
                .header("Authorization", "Bearer " + caller.token()));
    }

    @Test
    @DisplayName("Taking an alert over should mark it, audit it, drop it from the open list and tell the ward's screens")
    void acknowledgeFlow() throws Exception {
        chart(Map.of("spo2", 88));
        String alertId = alertId(patient, 0);
        Caller nurse = caller("NURSE", WARD);
        MvcResult otherScreen = open(caller("DOCTOR", WARD), null);

        acknowledge(nurse, alertId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.data.acknowledgedByStaffId").value(nurse.staffId()));

        assertThat(jdbc.queryForObject("SELECT handled_by_staff_id FROM medical_alert WHERE alert_id = ?",
                String.class, alertId)).isEqualTo(nurse.staffId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = 'UPDATE' "
                + "AND data_entity = 'medical_alert' AND target_id = ? AND actor_id = ?", Integer.class, alertId,
                nurse.userId())).isEqualTo(1);
        assertThat(count(content(otherScreen), "ALERT_ACKNOWLEDGED")).isEqualTo(1);
        mockMvc.perform(get("/api/v1/monitoring/alerts/unacknowledged")
                        .header("Authorization", "Bearer " + nurse.token()))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("A second take-over should answer 200 with the first one's result and change and announce nothing")
    void firstTakeOverWins() throws Exception {
        chart(Map.of("spo2", 88));
        String alertId = alertId(patient, 0);
        Caller first = caller("NURSE", WARD);
        Caller second = caller("DOCTOR", WARD);
        acknowledge(first, alertId).andExpect(status().isOk());
        MvcResult screen = open(second, null);

        acknowledge(second, alertId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.acknowledgedByStaffId").value(first.staffId()));

        assertThat(jdbc.queryForObject("SELECT handled_by_staff_id FROM medical_alert WHERE alert_id = ?",
                String.class, alertId)).isEqualTo(first.staffId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = 'UPDATE' "
                + "AND data_entity = 'medical_alert'", Integer.class)).isEqualTo(1);
        assertThat(count(content(screen), "ALERT_ACKNOWLEDGED")).isZero();
    }

    @Test
    @DisplayName("Callers pressing at the same moment should produce exactly one winner and one audit entry")
    void concurrentTakeOver() throws Exception {
        chart(Map.of("spo2", 88));
        String alertId = alertId(patient, 0);
        List<Caller> callers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            callers.add(caller(i % 2 == 0 ? "NURSE" : "DOCTOR", WARD));
        }

        List<String> winners = inParallel(callers.size(), index -> {
            String body = acknowledge(callers.get(index), alertId).andExpect(status().isOk()).andReturn()
                    .getResponse().getContentAsString();
            Matcher matcher = Pattern.compile("\"acknowledgedByStaffId\":\"([^\"]+)\"").matcher(body);
            return matcher.find() ? matcher.group(1) : null;
        });

        assertThat(winners).doesNotContainNull().containsOnly(winners.getFirst());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = 'UPDATE' "
                + "AND data_entity = 'medical_alert'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("An alert of another ward, an unknown alert and a caller without ward should all be 404")
    void takeOverIsScopedToTheWard() throws Exception {
        chart(Map.of("spo2", 88));
        String alertId = alertId(patient, 0);

        acknowledge(caller("NURSE", OTHER_WARD), alertId).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ALT_001"));
        acknowledge(caller("NURSE"), alertId).andExpect(status().isNotFound());
        acknowledge(caller("NURSE", WARD), "alr_unknown").andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT processing_status FROM medical_alert WHERE alert_id = ?",
                String.class, alertId)).isEqualTo("TRIGGERED");
    }

    @Test
    @DisplayName("Other roles should be refused, and a caller with no ward should be refused a stream")
    void rolesAndWards() throws Exception {
        chart(Map.of("spo2", 88));
        String alertId = alertId(patient, 0);

        acknowledge(caller("RECEPTIONIST", WARD), alertId).andExpect(status().isForbidden());
        mockMvc.perform(get(STREAM).header("Authorization", "Bearer " + caller("NURSE").token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(STREAM)).andExpect(status().isUnauthorized());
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
