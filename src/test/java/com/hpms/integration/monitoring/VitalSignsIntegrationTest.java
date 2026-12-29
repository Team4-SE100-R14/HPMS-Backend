package com.hpms.integration.monitoring;

import java.util.ArrayList;
import com.hpms.support.MonitoringConfigFixture;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.support.InpatientFixture;
import com.hpms.support.InpatientFixture.Admission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-REC-05.1.a to 05.1.c end to end: real tokens, a real PostgreSQL (append-only trigger, unique sheet code), real
 * audit rows.
 */
class VitalSignsIntegrationTest extends AbstractIntegrationTest {

    private static final String VITALS = "/api/v1/monitoring/vitals";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private MonitoringConfigProvider monitoringConfig;

    private InpatientFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new InpatientFixture(jdbc);
        MonitoringConfigFixture.seed(jdbc);
        monitoringConfig.refresh();
    }

    private record Caller(String userId, String staffId, String token) {
    }

    private Caller caller(String role, String... wards) {
        String[] staff = fixture.staff(role);
        String token = jwtTokenService.issueAccessToken(staff[0], role, "ses_" + UUID.randomUUID(), List.of(wards));
        return new Caller(staff[0], staff[1], token);
    }

    private String sheet(String inpatientId, String measuredAt, String values) {
        return "{\"inpatientId\":\"" + inpatientId + "\",\"measuredAt\":\"" + measuredAt + "\"" + values + "}";
    }

    private static final String ALL_SIX = ",\"pulseRate\":88,\"temperature\":37.2,\"systolicBp\":120,"
            + "\"diastolicBp\":80,\"respiratoryRate\":16,\"spo2\":97";

    private static String minutesAgo(long minutes) {
        return Instant.now().minus(minutes, ChronoUnit.MINUTES).toString();
    }

    private ResultActions save(Caller caller, String body) throws Exception {
        return mockMvc.perform(post(VITALS).header("Authorization", "Bearer " + caller.token())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("A complete sheet should be stored, get an SH-YY-xxxx code, be COMPLETE and be audited without values")
    void completeSheet() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");
        Caller nurse = caller("NURSE", InpatientFixture.WARD);

        save(nurse, sheet(admission.inpatientId(), minutesAgo(1), ALL_SIX))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.vitalsCode").value(matchesPattern("SH-\\d{2}-0001")))
                .andExpect(jsonPath("$.data.completeness").value("COMPLETE"))
                .andExpect(jsonPath("$.data.missingParameters").isEmpty())
                .andExpect(jsonPath("$.data.recordedByStaffId").value(nurse.staffId()));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_signs_record WHERE inpatient_id = ?",
                Integer.class, admission.inpatientId())).isEqualTo(1);
        List<SystemAuditLog> audits = auditLogRepository.findAll().stream()
                .filter(entry -> "ADD".equals(entry.getActionType()) && "vital_signs_record".equals(entry.getDataEntity()))
                .toList();
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().getChangeDiff()).contains("COMPLETE");
        // only these fields: no measured value (a value such as 88 could also match part of a generated id)
        assertThat(jdbc.queryForList("SELECT jsonb_object_keys(change_diff) FROM system_audit_log "
                + "WHERE action_type = 'ADD' AND data_entity = 'vital_signs_record'", String.class))
                .containsExactlyInAnyOrder("vitalsCode", "inpatientId", "completeness");
    }

    @Test
    @DisplayName("A doctor may chart too, and codes count up")
    void doctorCharts() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");

        save(caller("DOCTOR", InpatientFixture.WARD), sheet(admission.inpatientId(), minutesAgo(2), ALL_SIX)).andExpect(status().isCreated());
        save(caller("NURSE", InpatientFixture.WARD), sheet(admission.inpatientId(), minutesAgo(1), ALL_SIX))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.vitalsCode").value(endsWith("-0002")));
    }

    @Test
    @DisplayName("A partial sheet should be stored as INCOMPLETE_VITAL_SIGNS and name what is missing, never as normal")
    void partialSheet() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");

        save(caller("NURSE", InpatientFixture.WARD), sheet(admission.inpatientId(), minutesAgo(1), ",\"spo2\":93,\"pulseRate\":110"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.completeness").value("INCOMPLETE_VITAL_SIGNS"))
                .andExpect(jsonPath("$.data.missingParameters").value(contains(
                        "RESPIRATORY_RATE", "SYSTOLIC_BP", "DIASTOLIC_BP", "TEMPERATURE")));

        // the missing values are NULL in the table, not zero or a default
        assertThat(jdbc.queryForObject("SELECT temperature IS NULL AND systolic_bp IS NULL FROM vital_signs_record",
                Boolean.class)).isTrue();
    }

    @Test
    @DisplayName("A sheet without any measured value is refused")
    void emptySheet() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");

        save(caller("NURSE", InpatientFixture.WARD), sheet(admission.inpatientId(), minutesAgo(1), ""))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("VIT_009"));
    }

    @Test
    @DisplayName("Out-of-range values and a diastolic pressure not below the systolic one should store nothing")
    void rangeViolations() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");
        Caller nurse = caller("NURSE", InpatientFixture.WARD);

        save(nurse, sheet(admission.inpatientId(), minutesAgo(1), ",\"temperature\":45.1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.temperature").value("Value falls outside acceptable physiological limits."));
        save(nurse, sheet(admission.inpatientId(), minutesAgo(1), ",\"spo2\":49"))
                .andExpect(status().isBadRequest());
        save(nurse, sheet(admission.inpatientId(), minutesAgo(1), ",\"systolicBp\":100,\"diastolicBp\":100"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("VIT_005"));
        // the boundaries themselves are valid
        save(nurse, sheet(admission.inpatientId(), minutesAgo(1),
                ",\"temperature\":30.0,\"systolicBp\":260,\"diastolicBp\":30,\"pulseRate\":250,\"respiratoryRate\":8,\"spo2\":100"))
                .andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_signs_record", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("A measurement time in the future is refused")
    void futureTime() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");

        save(caller("NURSE", InpatientFixture.WARD), sheet(admission.inpatientId(), Instant.now().plus(10, ChronoUnit.MINUTES).toString(), ALL_SIX))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("VIT_008"));
    }

    @Test
    @DisplayName("Only a record under treatment accepts sheets: discharged and not yet admitted are refused")
    void statusMismatch() throws Exception {
        Caller nurse = caller("NURSE", InpatientFixture.WARD);
        for (String status : List.of("DISCHARGED", "INITIALIZED")) {
            Admission admission = fixture.admit(status);
            save(nurse, sheet(admission.inpatientId(), minutesAgo(1), ALL_SIX))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("VIT_007"));
            mockMvc.perform(get("/api/v1/monitoring/inpatients/" + admission.inpatientId() + "/vitals-context")
                            .header("Authorization", "Bearer " + nurse.token()))
                    .andExpect(status().isConflict());
        }
        save(nurse, sheet("inp_missing", minutesAgo(1), ALL_SIX))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("VIT_006"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_signs_record", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Roles other than nurse and doctor are refused")
    void otherRoles() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");
        for (String role : List.of("ADMIN", "RECEPTIONIST", "PARACLINICAL_TECHNICIAN")) {
            save(caller(role), sheet(admission.inpatientId(), minutesAgo(1), ALL_SIX)).andExpect(status().isForbidden());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vital_signs_record", Integer.class)).isZero();
    }

    @Test
    @DisplayName("The form context should show the patient, the bed, the limits and the last valid sheet")
    void formContext() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");
        Caller nurse = caller("NURSE", InpatientFixture.WARD);
        save(nurse, sheet(admission.inpatientId(), minutesAgo(30), ALL_SIX)).andExpect(status().isCreated());
        save(nurse, sheet(admission.inpatientId(), minutesAgo(5), ",\"spo2\":95")).andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/monitoring/inpatients/" + admission.inpatientId() + "/vitals-context")
                        .header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.patientCode").value(admission.patientCode()))
                .andExpect(jsonPath("$.data.patientFullName").value("Tran Van B"))
                .andExpect(jsonPath("$.data.bedId").value(admission.bedId()))
                .andExpect(jsonPath("$.data.departmentCode").value(InpatientFixture.WARD))
                .andExpect(jsonPath("$.data.limits.length()").value(6))
                .andExpect(jsonPath("$.data.latestVitals.spo2").value(95))
                .andExpect(jsonPath("$.data.latestVitals.completeness").value("INCOMPLETE_VITAL_SIGNS"));
    }

    @Test
    @DisplayName("The worklist should hold the admitted patients of the wards in the token only")
    void worklist() throws Exception {
        Admission underTreatment = fixture.admit("UNDER_TREATMENT");
        fixture.admit("DISCHARGED");

        mockMvc.perform(get("/api/v1/monitoring/inpatients")
                        .header("Authorization", "Bearer " + caller("NURSE", InpatientFixture.WARD).token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].inpatientId").value(underTreatment.inpatientId()));
        mockMvc.perform(get("/api/v1/monitoring/inpatients")
                        .header("Authorization", "Bearer " + caller("NURSE", "DEP_OTHER").token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(get("/api/v1/monitoring/inpatients")
                        .header("Authorization", "Bearer " + caller("NURSE").token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("GET /monitoring/inpatients returns the latest evaluated vital readings on load and clears RED once normal vitals are evaluated")
    void admittedPatientsIncludesLatestEvaluatedReadings() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");
        Caller nurse = caller("NURSE", InpatientFixture.WARD);

        String redBody = sheet(admission.inpatientId(), minutesAgo(5),
                ",\"pulseRate\":88,\"temperature\":37.0,\"systolicBp\":120,\"diastolicBp\":80,\"respiratoryRate\":16,\"spo2\":88");
        save(nurse, redBody).andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/monitoring/inpatients")
                        .header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].latestMeasuredAt").isNotEmpty())
                .andExpect(jsonPath("$.data[0].latestReadings[?(@.parameter=='SPO2')].level").value(contains("RED")));

        save(nurse, sheet(admission.inpatientId(), minutesAgo(1), ALL_SIX)).andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/monitoring/inpatients")
                        .header("Authorization", "Bearer " + nurse.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].latestReadings[?(@.parameter=='SPO2')].level").value(contains("NORMAL")));
    }

    @Test
    @DisplayName("Sheets saved at the same moment should get different codes")
    void concurrentCodes() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");
        Caller nurse = caller("NURSE", InpatientFixture.WARD);
        String body = sheet(admission.inpatientId(), minutesAgo(1), ALL_SIX);

        List<Integer> statuses = inParallel(5, () -> save(nurse, body).andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(201);
        List<String> codes = jdbc.queryForList("SELECT vitals_code FROM vital_signs_record ORDER BY vitals_code", String.class);
        assertThat(codes).hasSize(5).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("The table is append-only: no delete, no edit, a void only once and only through its own columns")
    void appendOnly() throws Exception {
        Admission admission = fixture.admit("UNDER_TREATMENT");
        Caller nurse = caller("NURSE", InpatientFixture.WARD);
        save(nurse, sheet(admission.inpatientId(), minutesAgo(1), ALL_SIX)).andExpect(status().isCreated());

        assertThatThrownBy(() -> jdbc.update("DELETE FROM vital_signs_record")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE vital_signs_record SET spo2 = 80")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE vital_signs_record SET voided_at = now()"))
                .as("a void needs who and why").isInstanceOf(DataAccessException.class);

        jdbc.update("UPDATE vital_signs_record SET voided_at = now(), voided_by = ?, void_reason = 'Wrong patient'",
                nurse.staffId());
        assertThatThrownBy(() -> jdbc.update("UPDATE vital_signs_record SET void_reason = 'Other'"))
                .as("a void is final").isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT spo2 FROM vital_signs_record", Integer.class)).isEqualTo(97);
    }

    @Test
    @DisplayName("The threshold configuration should hold the SRS values and the alerting policy")
    void thresholdSeed() {
        // the rows are seeded for every test; emptied here so the constraints, not the primary keys, are what refuse
        jdbc.update("DELETE FROM vital_threshold_config");
        jdbc.update("DELETE FROM monitoring_setting");
        jdbc.update("INSERT INTO vital_threshold_config (parameter_name, red_low_max, yellow_low_max, yellow_high_min, "
                + "red_high_min) VALUES ('SPO2', 91, 93, NULL, NULL)");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO vital_threshold_config (parameter_name, red_low_max, "
                + "yellow_low_max) VALUES ('PULSE_RATE', 60, 50)")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO monitoring_setting (setting_key, setting_value) "
                + "VALUES ('ALERT_SUPPRESSION_MINUTES', 0)")).isInstanceOf(DataAccessException.class);
    }

    private static <T> List<T> inParallel(int count, Callable<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch ready = new CountDownLatch(count);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return call.call();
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
}
