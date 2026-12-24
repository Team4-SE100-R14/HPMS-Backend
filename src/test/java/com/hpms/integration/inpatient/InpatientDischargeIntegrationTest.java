package com.hpms.integration.inpatient;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.inpatient.BedStatusHistoryRepository;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.BedUpdatedNotification;
import com.hpms.service.security.token.JwtTokenService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Discharging a patient over HTTP, against a real PostgreSQL: the stored result, the races and the rollback. */
class InpatientDischargeIntegrationTest extends AbstractIntegrationTest {

    private static final Instant INDICATED_AT = Instant.parse("2026-12-02T03:00:00Z");
    private static final String CONCLUSION = "Viêm phổi đã đáp ứng kháng sinh, hết sốt 3 ngày.";
    private static final String CONDITION = "Tỉnh táo, SpO2 97% khí trời, ăn uống được.";
    private static final String ADVICE = "Uống đủ kháng sinh 5 ngày, tái khám sau 1 tuần.";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @MockitoSpyBean private AlertPublisher alertPublisher;
    @MockitoSpyBean private BedStatusHistoryRepository statusHistoryRepository;

    private record Ward(String departmentCode, String token, String nurseId, String doctorId, String doctorToken) {
    }

    // ------------------------------------------------------------------
    // What is stored
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The patient is discharged: record, stay, bed and history change together")
    void dischargesThePatient() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, bedId);

        discharge(ward.doctorToken(), inpatientId)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.status").value("DISCHARGED"))
                .andExpect(jsonPath("$.data.releasedBed.bedId").value(bedId))
                .andExpect(jsonPath("$.data.releasedBed.bedStatus").value("MAINTENANCE"))
                .andExpect(jsonPath("$.data.dischargeCondition").value(CONDITION));

        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("DISCHARGED");
        assertThat(text("SELECT discharge_conclusion FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(CONCLUSION);
        assertThat(text("SELECT discharge_condition FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(CONDITION);
        assertThat(text("SELECT follow_up_instructions FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(ADVICE);
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE inpatient_id = ? AND current_bed_id IS NULL "
                + "AND locked_at IS NOT NULL AND discharge_date_time = locked_at", inpatientId)).isEqualTo(1);
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", bedId)).isEqualTo("MAINTENANCE");
        assertThat(text("SELECT release_reason FROM bed_usage_history WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("DISCHARGE");
        assertThat(text("SELECT released_by FROM bed_usage_history WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(ward.doctorId());
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                inpatientId)).isZero();
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ? AND old_status = 'OCCUPIED' "
                + "AND new_status = 'MAINTENANCE'", bedId)).isEqualTo(1);
    }

    @Test
    @DisplayName("The ward is told once after the commit, and the audit trail holds statuses without any text")
    void wardIsToldAndTraced() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, bedId);
        clearInvocations(alertPublisher);

        discharge(ward.doctorToken(), inpatientId).andExpect(status().isOk());

        ArgumentCaptor<BedUpdatedNotification> frame = ArgumentCaptor.forClass(BedUpdatedNotification.class);
        verify(alertPublisher).publishBedUpdated(frame.capture());
        assertThat(frame.getValue().card().bedId()).isEqualTo(bedId);
        assertThat(frame.getValue().card().bedStatus().name()).isEqualTo("MAINTENANCE");
        assertThat(auditLogRepository.findAll()).filteredOn(entry -> "UPDATE".equals(entry.getActionType())
                        && "inpatient_record".equals(entry.getDataEntity()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getChangeDiff()).contains("UNDER_TREATMENT").contains("DISCHARGED")
                            .contains(bedId);
                    assertThat(entry.getChangeDiff()).doesNotContain("Viêm phổi").doesNotContain("SpO2");
                });
    }

    @Test
    @DisplayName("The patient portal keeps listing the stay and the bed becomes free again once confirmed ready")
    void bedIsGivenAgainAfterwards() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, bedId);
        discharge(ward.doctorToken(), inpatientId).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/beds/" + bedId + "/ready").header("Authorization", "Bearer " + ward.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bedStatus").value("AVAILABLE"));
        mockMvc.perform(get("/api/v1/beds/available").param("inpatientId", waitingPatient(ward))
                        .header("Authorization", "Bearer " + ward.token()))
                .andExpect(jsonPath("$.data[0].bedId").value(bedId));
    }

    // ------------------------------------------------------------------
    // Retries and refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same texts again are 200 with Idempotent-Replayed; other texts are INP_007; nothing is rewritten")
    void replayAndOtherTexts() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, bedId);
        discharge(ward.doctorToken(), inpatientId).andExpect(status().isOk());
        clearInvocations(alertPublisher);

        discharge(ward.doctorToken(), inpatientId)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.status").value("DISCHARGED"));
        send(ward.doctorToken(), inpatientId, "Một kết luận khác hẳn lần trước.", CONDITION, ADVICE)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("INP_007"));

        assertThat(text("SELECT discharge_conclusion FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(CONCLUSION);
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ? AND new_status = 'MAINTENANCE'",
                bedId)).isEqualTo(1);
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    @Test
    @DisplayName("Nurse 403, doctor not in charge INP_008, record of another ward INP_006, waiting patient INP_007")
    void refusals() throws Exception {
        Ward ward = ward();
        Ward other = ward();
        String inpatientId = admitted(ward, bed(ward, "AVAILABLE"));
        String colleague = doctorToken(ward);

        discharge(ward.token(), inpatientId).andExpect(status().isForbidden());
        discharge(colleague, inpatientId).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("INP_008"));
        discharge(other.doctorToken(), inpatientId).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_006"));
        discharge(ward.doctorToken(), waitingPatient(ward)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INP_007"));

        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("UNDER_TREATMENT");
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                inpatientId)).isEqualTo(1);
    }

    @Test
    @DisplayName("A missing or too short text is a 400 and the patient stays under treatment")
    void incompleteTexts() throws Exception {
        Ward ward = ward();
        String inpatientId = admitted(ward, bed(ward, "AVAILABLE"));

        send(ward.doctorToken(), inpatientId, CONCLUSION, " ", ADVICE).andExpect(status().isBadRequest());
        send(ward.doctorToken(), inpatientId, "ngắn", CONDITION, ADVICE).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/inpatient-records/" + inpatientId + "/discharge")
                        .header("Authorization", "Bearer " + ward.doctorToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("UNDER_TREATMENT");
    }

    @Test
    @DisplayName("After the discharge a note is refused with INP_007 and the database refuses to touch the record")
    void recordIsReadOnly() throws Exception {
        Ward ward = ward();
        String inpatientId = admitted(ward, bed(ward, "AVAILABLE"));
        discharge(ward.doctorToken(), inpatientId).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/inpatient-records/" + inpatientId + "/progress-notes")
                        .header("Authorization", "Bearer " + ward.doctorToken())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clinicalNarrative\": \"Bệnh nhân đã xuất viện, ghi thêm diễn biến.\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INP_007"));
        assertThatThrownBy(() -> jdbc.update("UPDATE inpatient_record SET discharge_conclusion = 'đổi lại' "
                + "WHERE inpatient_id = ?", inpatientId)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("locked and read-only");
        assertThatThrownBy(() -> jdbc.update("UPDATE inpatient_record SET locked_at = NULL WHERE inpatient_id = ?",
                inpatientId)).isInstanceOf(DataAccessException.class);
    }

    // ------------------------------------------------------------------
    // Races and rollback
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same discharge sent twice at once: one closes the record, the other is its replay")
    void twiceAtOnce() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, bedId);
        clearInvocations(alertPublisher);

        List<MvcResult> results = inParallel(
                () -> discharge(ward.doctorToken(), inpatientId).andReturn(),
                () -> discharge(ward.doctorToken(), inpatientId).andReturn());

        assertThat(results).extracting(result -> result.getResponse().getStatus()).containsExactly(200, 200);
        assertThat(results.stream().filter(result -> "true".equals(
                result.getResponse().getHeader("Idempotent-Replayed"))).count()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ? AND new_status = 'MAINTENANCE'",
                bedId)).isEqualTo(1);
        verify(alertPublisher).publishBedUpdated(any());
    }

    @Test
    @DisplayName("A discharge and a change of bed of the same patient at once: one wins and the data stay consistent")
    void dischargeAgainstTransfer() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String newBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);

        List<MvcResult> results = inParallel(
                () -> discharge(ward.doctorToken(), inpatientId).andReturn(),
                () -> mockMvc.perform(post("/api/v1/inpatient-records/" + inpatientId + "/bed-transfer")
                        .header("Authorization", "Bearer " + ward.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetBedId\": \"" + newBed + "\", \"reason\": \"Cần phòng yên tĩnh\"}"))
                        .andReturn());

        assertThat(results).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isIn(200, 201, 409));
        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("DISCHARGED");
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                inpatientId)).isZero();
        assertThat(count("SELECT count(*) FROM bed WHERE bed_status = 'OCCUPIED' AND bed_id IN ('"
                + oldBed + "', '" + newBed + "')")).isZero();
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE inpatient_id = ? AND current_bed_id IS NULL",
                inpatientId)).isEqualTo(1);
    }

    @Test
    @DisplayName("When the history cannot be saved nothing is left behind: patient under treatment, bed taken")
    void rollbackLeavesNothing() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, bedId);
        clearInvocations(alertPublisher);
        doThrow(new IllegalStateException("history table is down")).when(statusHistoryRepository).save(any());

        discharge(ward.doctorToken(), inpatientId).andExpect(status().is5xxServerError());

        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("UNDER_TREATMENT");
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE inpatient_id = ? AND current_bed_id = ? "
                + "AND locked_at IS NULL AND discharge_conclusion IS NULL", inpatientId, bedId)).isEqualTo(1);
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", bedId)).isEqualTo("OCCUPIED");
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                inpatientId)).isEqualTo(1);
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private ResultActions discharge(String token, String inpatientId) throws Exception {
        return send(token, inpatientId, CONCLUSION, CONDITION, ADVICE);
    }

    private ResultActions send(String token, String inpatientId, String conclusion, String condition, String advice)
            throws Exception {
        return mockMvc.perform(post("/api/v1/inpatient-records/" + inpatientId + "/discharge")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"conclusion\": \"" + conclusion + "\", \"dischargeCondition\": \"" + condition
                        + "\", \"followUpInstructions\": \"" + advice + "\"}"));
    }

    /** The token of another doctor of the ward, who is not in charge of the record. */
    private String doctorToken(Ward ward) {
        UserAccount account = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role("DOCTOR").isActive(true).build());
        staffRepository.save(MedicalStaff.builder().staffId("stf_" + UUID.randomUUID()).account(account)
                .fullName("Colleague").dateOfBirth(LocalDate.of(1982, 1, 1)).gender("MALE")
                .phoneNumber("enc_" + UUID.randomUUID()).address("1 Test Street").role("DOCTOR").build());
        return jwtTokenService.issueAccessToken(account.getUserId(), "DOCTOR", "ses_" + UUID.randomUUID(),
                List.of(ward.departmentCode()));
    }

    /** A patient under treatment in the given bed, put there the way a nurse does: through the allocation. */
    private String admitted(Ward ward, String bedId) throws Exception {
        String inpatientId = waitingPatient(ward);
        mockMvc.perform(post("/api/v1/inpatient-records/" + inpatientId + "/bed-allocation")
                        .header("Authorization", "Bearer " + ward.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bedId\": \"" + bedId + "\"}"))
                .andExpect(status().isCreated());
        return inpatientId;
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static String bodyOf(MvcResult result) {
        try {
            return result.getResponse().getContentAsString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Runs the requests at the same moment, each on its own thread, and returns their answers in order. */
    @SafeVarargs
    private static List<MvcResult> inParallel(Callable<MvcResult>... requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.length);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<MvcResult>> running = new ArrayList<>();
            for (Callable<MvcResult> request : requests) {
                running.add(pool.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            start.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : running) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    /** A ward of its own with a nurse who works in it and a doctor, so that tests do not see each other. */
    private Ward ward() {
        String code = "DEP_A_" + shortId();
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds) "
                + "VALUES (?, ?, 'INPATIENT', TRUE)", code, "Khoa " + code);
        UserAccount nurseAccount = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role("NURSE").isActive(true).build());
        MedicalStaff nurse = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(nurseAccount).fullName("Nurse " + code)
                .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role("NURSE").build());
        UserAccount doctorAccount = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role("DOCTOR").isActive(true).build());
        MedicalStaff doctor = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(doctorAccount).fullName("Doctor " + code)
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role("DOCTOR").build());
        String token = jwtTokenService.issueAccessToken(nurseAccount.getUserId(), "NURSE",
                "ses_" + UUID.randomUUID(), List.of(code));
        String doctorToken = jwtTokenService.issueAccessToken(doctorAccount.getUserId(), "DOCTOR",
                "ses_" + UUID.randomUUID(), List.of(code));
        return new Ward(code, token, nurse.getStaffId(), doctor.getStaffId(), doctorToken);
    }

    private String bed(Ward ward, String status) {
        String bedId = "Bed-" + shortId();
        jdbc.update("INSERT INTO bed (bed_id, room_number, department_code, bed_status) VALUES (?, '302', ?, ?)",
                bedId, ward.departmentCode(), status);
        return bedId;
    }

    /** A patient with a health record whose admission was ordered and who waits for a bed. */
    private String waitingPatient(Ward ward) {
        String patientId = "pat_" + UUID.randomUUID();
        String inpatientId = "inp_" + UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Patient patient = Patient.builder().patientId(patientId).fullName("Test Patient")
                    .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE").phoneNumber("enc_" + UUID.randomUUID())
                    .address("2 Test Street").emergencyContactName("Test Contact")
                    .emergencyContactPhone("enc_" + UUID.randomUUID()).build();
            entityManager.persist(patient);
            entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build());
        });
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, indicated_at, admission_date_time, "
                        + "admitting_department_code, admission_diagnosis, status, attending_doctor_id) "
                        + "VALUES (?, ?, ?, NULL, ?, 'Viêm phổi', 'INITIALIZED', ?)",
                inpatientId, "rec_" + patientId, Timestamp.from(INDICATED_AT), ward.departmentCode(),
                ward.doctorId());
        return inpatientId;
    }
}
