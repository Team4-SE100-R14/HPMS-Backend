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
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Moving a patient to another bed and confirming a bed ready over HTTP, against a real PostgreSQL. */
class BedTransferIntegrationTest extends AbstractIntegrationTest {

    private static final Instant INDICATED_AT = Instant.parse("2026-12-02T03:00:00Z");
    private static final String REASON = "Bệnh nhân cần phòng yên tĩnh hơn";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @MockitoSpyBean private AlertPublisher alertPublisher;
    @MockitoSpyBean private BedStatusHistoryRepository statusHistoryRepository;

    private record Ward(String departmentCode, String token, String nurseId, String doctorId) {
    }

    // ------------------------------------------------------------------
    // What is stored
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The patient is moved: the old stay ends, the new one begins, beds and record follow, date is kept")
    void movesThePatient() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String newBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);
        Timestamp admittedAt = jdbc.queryForObject(
                "SELECT admission_date_time FROM inpatient_record WHERE inpatient_id = ?", Timestamp.class, inpatientId);

        transfer(ward.token(), inpatientId, newBed, REASON)
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.bedId").value(newBed))
                .andExpect(jsonPath("$.data.bedStatus").value("OCCUPIED"))
                .andExpect(jsonPath("$.data.inpatientId").value(inpatientId));

        assertThat(text("SELECT current_bed_id FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(newBed);
        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("UNDER_TREATMENT");
        assertThat(jdbc.queryForObject("SELECT admission_date_time FROM inpatient_record WHERE inpatient_id = ?",
                Timestamp.class, inpatientId)).isEqualTo(admittedAt);
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", newBed)).isEqualTo("OCCUPIED");
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", oldBed)).isEqualTo("MAINTENANCE");
        assertThat(text("SELECT release_reason FROM bed_usage_history WHERE bed_id = ?", oldBed))
                .isEqualTo("BED_TRANSFER");
        assertThat(text("SELECT transfer_reason FROM bed_usage_history WHERE bed_id = ?", oldBed)).isEqualTo(REASON);
        assertThat(text("SELECT released_by FROM bed_usage_history WHERE bed_id = ?", oldBed))
                .isEqualTo(ward.nurseId());
        assertThat(text("SELECT assigned_by FROM bed_usage_history WHERE bed_id = ?", newBed))
                .isEqualTo(ward.nurseId());
        Timestamp endedAt = jdbc.queryForObject("SELECT end_time FROM bed_usage_history WHERE bed_id = ?",
                Timestamp.class, oldBed);
        Timestamp startedAt = jdbc.queryForObject("SELECT start_time FROM bed_usage_history WHERE bed_id = ?",
                Timestamp.class, newBed);
        assertThat(endedAt).isEqualTo(startedAt);
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                inpatientId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ? AND old_status = 'OCCUPIED' "
                + "AND new_status = 'MAINTENANCE'", oldBed)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ? AND old_status = 'AVAILABLE' "
                + "AND new_status = 'OCCUPIED'", newBed)).isEqualTo(1);
    }

    @Test
    @DisplayName("The ward gets two frames after the commit, and the audit trail holds codes without name or reason")
    void wardIsToldAndTraced() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String newBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);
        clearInvocations(alertPublisher);

        transfer(ward.token(), inpatientId, newBed, REASON).andExpect(status().isCreated());

        ArgumentCaptor<BedUpdatedNotification> frames = ArgumentCaptor.forClass(BedUpdatedNotification.class);
        verify(alertPublisher, times(2)).publishBedUpdated(frames.capture());
        assertThat(frames.getAllValues()).extracting(frame -> frame.card().bedId())
                .containsExactlyInAnyOrder(oldBed, newBed);
        assertThat(frames.getAllValues()).filteredOn(frame -> frame.card().bedId().equals(oldBed))
                .singleElement().satisfies(frame -> assertThat(frame.card().bedStatus().name()).isEqualTo("MAINTENANCE"));
        assertThat(auditLogRepository.findAll()).filteredOn(entry -> "UPDATE".equals(entry.getActionType())
                        && "bed_usage_history".equals(entry.getDataEntity()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getChangeDiff()).contains(inpatientId).contains(oldBed).contains(newBed);
                    assertThat(entry.getChangeDiff()).doesNotContain("Test Patient").doesNotContain(REASON);
                });
    }

    @Test
    @DisplayName("The doctor of the ward may move the patient too, and the board shows the new bed")
    void doctorMoves() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String newBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);
        String doctorUserId = staffRepository.findById(ward.doctorId()).orElseThrow().getAccount().getUserId();
        String doctorToken = jwtTokenService.issueAccessToken(doctorUserId, "DOCTOR",
                "ses_" + UUID.randomUUID(), List.of(ward.departmentCode()));

        transfer(doctorToken, inpatientId, newBed, REASON).andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/beds/" + newBed).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inpatientId").value(inpatientId));
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same nurse asking again is 200 with Idempotent-Replayed; nothing is written or sent twice")
    void replay() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String newBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);
        transfer(ward.token(), inpatientId, newBed, REASON).andExpect(status().isCreated());
        clearInvocations(alertPublisher);

        transfer(ward.token(), inpatientId, newBed, REASON)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.bedId").value(newBed));

        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ?", inpatientId)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ?", oldBed)).isEqualTo(2);
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A target that is not free is INP_012; the patient stays where they are and nothing is sent")
    void targetNotFree() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);
        clearInvocations(alertPublisher);
        for (String bedStatus : new String[]{"OCCUPIED", "MAINTENANCE", "PENDING_DISINFECTION"}) {
            String target = bed(ward, bedStatus);

            transfer(ward.token(), inpatientId, target, REASON)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("INP_012"));

            assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", target)).isEqualTo(bedStatus);
        }
        assertThat(text("SELECT current_bed_id FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(oldBed);
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", oldBed)).isEqualTo("OCCUPIED");
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                inpatientId)).isEqualTo(1);
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    @Test
    @DisplayName("Scope: another department's bed INP_014, same bed INP_017, unknown bed INP_010, foreign record INP_006")
    void scopeRefusals() throws Exception {
        Ward ward = ward();
        Ward other = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);

        transfer(ward.token(), inpatientId, bed(other, "AVAILABLE"), REASON).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INP_014"));
        transfer(ward.token(), inpatientId, oldBed, REASON).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INP_017"));
        transfer(ward.token(), inpatientId, "Bed-NONE", REASON).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_010"));
        transfer(other.token(), inpatientId, bed(other, "AVAILABLE"), REASON).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_006"));

        assertThat(text("SELECT current_bed_id FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(oldBed);
    }

    @Test
    @DisplayName("A patient who waits for a bed is INP_007; a reason of spaces or under 5 characters is a 400")
    void stateAndReason() throws Exception {
        Ward ward = ward();
        String target = bed(ward, "AVAILABLE");

        transfer(ward.token(), waitingPatient(ward), target, REASON).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INP_007"));

        String inpatientId = admitted(ward, bed(ward, "AVAILABLE"));
        transfer(ward.token(), inpatientId, target, "     ").andExpect(status().isBadRequest());
        transfer(ward.token(), inpatientId, target, "abcd").andExpect(status().isBadRequest());
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", target)).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("Only nurses and doctors move a patient")
    void otherRolesAreRefused() throws Exception {
        Ward ward = ward();
        String inpatientId = admitted(ward, bed(ward, "AVAILABLE"));
        String token = jwtTokenService.issueAccessToken("usr_" + UUID.randomUUID(), "ADMIN",
                "ses_" + UUID.randomUUID(), List.of(ward.departmentCode()));

        transfer(token, inpatientId, bed(ward, "AVAILABLE"), REASON).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Races
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Two patients are moved to the same free bed at once: one wins, the other gets INP_012")
    void sameTargetTwoPatients() throws Exception {
        Ward ward = ward();
        String firstBed = bed(ward, "AVAILABLE");
        String secondBed = bed(ward, "AVAILABLE");
        String target = bed(ward, "AVAILABLE");
        String firstPatient = admitted(ward, firstBed);
        String secondPatient = admitted(ward, secondBed);

        List<MvcResult> results = inParallel(
                () -> transfer(ward.token(), firstPatient, target, REASON).andReturn(),
                () -> transfer(ward.token(), secondPatient, target, REASON).andReturn());

        assertThat(results).extracting(result -> result.getResponse().getStatus()).containsExactlyInAnyOrder(201, 409);
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE bed_id = ? AND end_time IS NULL", target))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE current_bed_id = ?", target)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE end_time IS NULL AND inpatient_id IN ('"
                + firstPatient + "', '" + secondPatient + "')")).isEqualTo(2);
    }

    @Test
    @DisplayName("Two patients swap beds at once: neither waits for the other forever, and the beds stay consistent")
    void swapDoesNotDeadlock() throws Exception {
        Ward ward = ward();
        String bedA = bed(ward, "AVAILABLE");
        String bedB = bed(ward, "AVAILABLE");
        String patientInA = admitted(ward, bedA);
        String patientInB = admitted(ward, bedB);

        List<MvcResult> results = inParallel(
                () -> transfer(ward.token(), patientInA, bedB, REASON).andReturn(),
                () -> transfer(ward.token(), patientInB, bedA, REASON).andReturn());

        assertThat(results).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isEqualTo(409));
        assertThat(text("SELECT current_bed_id FROM inpatient_record WHERE inpatient_id = ?", patientInA))
                .isEqualTo(bedA);
        assertThat(text("SELECT current_bed_id FROM inpatient_record WHERE inpatient_id = ?", patientInB))
                .isEqualTo(bedB);
        assertThat(count("SELECT count(*) FROM bed WHERE bed_status = 'OCCUPIED' AND bed_id IN ('"
                + bedA + "', '" + bedB + "')")).isEqualTo(2);
    }

    @Test
    @DisplayName("Chains of moves at once: every patient keeps exactly one open stay and every bed at most one")
    void manyAtOnce() throws Exception {
        Ward ward = ward();
        List<String> patients = new ArrayList<>();
        List<String> spare = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            patients.add(admitted(ward, bed(ward, "AVAILABLE")));
            spare.add(bed(ward, "AVAILABLE"));
        }
        List<Callable<MvcResult>> requests = new ArrayList<>();
        for (String patient : patients) {
            for (String target : spare) {
                requests.add(() -> transfer(ward.token(), patient, target, REASON).andReturn());
            }
        }

        List<MvcResult> results = inParallel(requests.toArray(new Callable[0]));

        assertThat(results.stream().filter(result -> result.getResponse().getStatus() == 201).count()).isEqualTo(4);
        assertThat(results).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isIn(200, 201, 409));
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE end_time IS NULL")).isEqualTo(4);
        assertThat(count("SELECT count(*) FROM bed WHERE bed_status = 'OCCUPIED'")).isEqualTo(4);
        assertThat(count("SELECT count(DISTINCT current_bed_id) FROM inpatient_record WHERE status = 'UNDER_TREATMENT'"))
                .isEqualTo(4);
        assertThat(count("SELECT count(*) FROM inpatient_record r WHERE NOT EXISTS (SELECT 1 FROM bed_usage_history u "
                + "WHERE u.inpatient_id = r.inpatient_id AND u.bed_id = r.current_bed_id AND u.end_time IS NULL)"))
                .isZero();
    }

    // ------------------------------------------------------------------
    // Rollback
    // ------------------------------------------------------------------

    @Test
    @DisplayName("When the history cannot be saved the patient stays in the old bed and nothing is sent")
    void rollbackLeavesThePatientWhereTheyWere() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String newBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);
        clearInvocations(alertPublisher);
        doThrow(new IllegalStateException("history table is down")).when(statusHistoryRepository).save(any());

        transfer(ward.token(), inpatientId, newBed, REASON).andExpect(status().is5xxServerError());

        assertThat(text("SELECT current_bed_id FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(oldBed);
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", oldBed)).isEqualTo("OCCUPIED");
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", newBed)).isEqualTo("AVAILABLE");
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL "
                + "AND bed_id = ?", inpatientId, oldBed)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE bed_id = ?", newBed)).isZero();
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    // ------------------------------------------------------------------
    // The bed is ready again
    // ------------------------------------------------------------------

    @Test
    @DisplayName("After the move the old bed is confirmed ready, and the next waiting patient can be given it")
    void readyThenGiven() throws Exception {
        Ward ward = ward();
        String oldBed = bed(ward, "AVAILABLE");
        String newBed = bed(ward, "AVAILABLE");
        String inpatientId = admitted(ward, oldBed);
        transfer(ward.token(), inpatientId, newBed, REASON).andExpect(status().isCreated());
        clearInvocations(alertPublisher);

        ready(ward.token(), oldBed)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.bedId").value(oldBed))
                .andExpect(jsonPath("$.data.bedStatus").value("AVAILABLE"));

        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", oldBed)).isEqualTo("AVAILABLE");
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ? AND old_status = 'MAINTENANCE' "
                + "AND new_status = 'AVAILABLE' AND changed_by_user_id = '" + ward.nurseId() + "'", oldBed))
                .isEqualTo(1);
        ArgumentCaptor<BedUpdatedNotification> frame = ArgumentCaptor.forClass(BedUpdatedNotification.class);
        verify(alertPublisher).publishBedUpdated(frame.capture());
        assertThat(frame.getValue().card().bedStatus().name()).isEqualTo("AVAILABLE");
        assertThat(auditLogRepository.findAll()).filteredOn(entry -> "bed".equals(entry.getDataEntity()))
                .singleElement().satisfies(entry -> assertThat(entry.getChangeDiff()).contains("MAINTENANCE"));
        mockMvc.perform(post("/api/v1/inpatient-records/" + waitingPatient(ward) + "/bed-allocation")
                        .header("Authorization", "Bearer " + ward.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bedId\": \"" + oldBed + "\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("A bed that is free, in use, or of another ward is refused: INP_016 and INP_010; nothing changes")
    void readyRefusals() throws Exception {
        Ward ward = ward();
        Ward other = ward();
        String free = bed(ward, "AVAILABLE");
        String inUse = bed(ward, "AVAILABLE");
        admitted(ward, inUse);
        String cleaning = bed(ward, "MAINTENANCE");
        clearInvocations(alertPublisher);

        ready(ward.token(), free).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("INP_016"));
        ready(ward.token(), inUse).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("INP_016"));
        ready(other.token(), cleaning).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_010"));
        ready(ward.token(), "Bed-NONE").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_010"));

        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", inUse)).isEqualTo("OCCUPIED");
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", cleaning)).isEqualTo("MAINTENANCE");
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    @Test
    @DisplayName("Two nurses confirm the same bed at once: one wins, the other gets INP_016; one history line")
    void readyRace() throws Exception {
        Ward ward = ward();
        String cleaning = bed(ward, "MAINTENANCE");

        List<MvcResult> results = inParallel(
                () -> ready(ward.token(), cleaning).andReturn(),
                () -> ready(ward.token(), cleaning).andReturn());

        assertThat(results).extracting(result -> result.getResponse().getStatus()).containsExactlyInAnyOrder(200, 409);
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ?", cleaning)).isEqualTo(1);
    }

    @Test
    @DisplayName("Only nurses and doctors confirm a bed ready")
    void readyOtherRolesAreRefused() throws Exception {
        Ward ward = ward();
        String token = jwtTokenService.issueAccessToken("usr_" + UUID.randomUUID(), "ADMIN",
                "ses_" + UUID.randomUUID(), List.of(ward.departmentCode()));

        ready(token, bed(ward, "MAINTENANCE")).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private ResultActions transfer(String token, String inpatientId, String targetBedId, String reason)
            throws Exception {
        return mockMvc.perform(post("/api/v1/inpatient-records/" + inpatientId + "/bed-transfer")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetBedId\": \"" + targetBedId + "\", \"reason\": \"" + reason + "\"}"));
    }

    private ResultActions ready(String token, String bedId) throws Exception {
        return mockMvc.perform(post("/api/v1/beds/" + bedId + "/ready").header("Authorization", "Bearer " + token));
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
        jdbc.update("INSERT INTO department (department_code, department_name, department_type) "
                + "VALUES (?, ?, 'INPATIENT')", code, "Khoa " + code);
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
        return new Ward(code, token, nurse.getStaffId(), doctor.getStaffId());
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
