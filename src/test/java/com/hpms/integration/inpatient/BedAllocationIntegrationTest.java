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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Giving a waiting patient a bed over HTTP, against a real PostgreSQL: the stored result, the races and the rollback. */
class BedAllocationIntegrationTest extends AbstractIntegrationTest {

    private static final Instant INDICATED_AT = Instant.parse("2026-12-02T03:00:00Z");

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
    @DisplayName("The bed is given: stay, bed, record, admission date and history are stored together")
    void givesTheBed() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = waitingPatient(ward);

        allocate(ward.token(), inpatientId, bedId)
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.bedId").value(bedId))
                .andExpect(jsonPath("$.data.bedStatus").value("OCCUPIED"))
                .andExpect(jsonPath("$.data.inpatientId").value(inpatientId));

        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("UNDER_TREATMENT");
        assertThat(text("SELECT current_bed_id FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(bedId);
        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", bedId)).isEqualTo("OCCUPIED");
        Timestamp startTime = jdbc.queryForObject(
                "SELECT start_time FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                Timestamp.class, inpatientId);
        Timestamp admittedAt = jdbc.queryForObject(
                "SELECT admission_date_time FROM inpatient_record WHERE inpatient_id = ?", Timestamp.class, inpatientId);
        Timestamp indicatedAt = jdbc.queryForObject(
                "SELECT indicated_at FROM inpatient_record WHERE inpatient_id = ?", Timestamp.class, inpatientId);
        assertThat(admittedAt).isEqualTo(startTime);
        assertThat(indicatedAt).isEqualTo(Timestamp.from(INDICATED_AT));
        assertThat(text("SELECT assigned_by FROM bed_usage_history WHERE inpatient_id = ?", inpatientId))
                .isEqualTo(ward.nurseId());
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ? AND old_status = 'AVAILABLE' "
                + "AND new_status = 'OCCUPIED' AND changed_by_user_id = '" + ward.nurseId() + "'", bedId)).isEqualTo(1);
    }

    @Test
    @DisplayName("The board shows the patient in the bed at once, and the audit trail holds codes and no name")
    void boardAndAuditAfterwards() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = waitingPatient(ward);

        allocate(ward.token(), inpatientId, bedId).andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/beds").header("Authorization", "Bearer " + ward.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].bedId").value(bedId))
                .andExpect(jsonPath("$.data[0].inpatientId").value(inpatientId))
                .andExpect(jsonPath("$.data[0].cardStatus").value("INCOMPLETE"));
        assertThat(auditLogRepository.findAll()).filteredOn(entry -> "bed_usage_history".equals(entry.getDataEntity()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getChangeDiff()).contains(inpatientId).contains(bedId);
                    assertThat(entry.getChangeDiff()).doesNotContain("Test Patient");
                });
    }

    @Test
    @DisplayName("The ward is told after the commit: one BED_UPDATED frame with the card of the taken bed")
    void wardIsTold() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");

        allocate(ward.token(), waitingPatient(ward), bedId).andExpect(status().isCreated());

        ArgumentCaptor<BedUpdatedNotification> frame = ArgumentCaptor.forClass(BedUpdatedNotification.class);
        verify(alertPublisher).publishBedUpdated(frame.capture());
        assertThat(frame.getValue().departmentCode()).isEqualTo(ward.departmentCode());
        assertThat(frame.getValue().card().bedId()).isEqualTo(bedId);
        assertThat(frame.getValue().card().bedStatus().name()).isEqualTo("OCCUPIED");
    }

    @Test
    @DisplayName("The same nurse asking again gets 200 with Idempotent-Replayed and nothing is written or sent twice")
    void replay() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = waitingPatient(ward);
        allocate(ward.token(), inpatientId, bedId).andExpect(status().isCreated());

        allocate(ward.token(), inpatientId, bedId)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.bedId").value(bedId));

        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ?", inpatientId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_status_history WHERE bed_id = ?", bedId)).isEqualTo(1);
        assertThat(auditLogRepository.findAll()
                .stream().filter(entry -> "bed_usage_history".equals(entry.getDataEntity())).count()).isEqualTo(1);
        verify(alertPublisher).publishBedUpdated(any());
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A bed in use, under maintenance or waiting for disinfection is refused with INP_012 and nothing changes")
    void bedNotFree() throws Exception {
        Ward ward = ward();
        String inpatientId = waitingPatient(ward);
        for (String bedStatus : new String[]{"OCCUPIED", "MAINTENANCE", "PENDING_DISINFECTION"}) {
            String bedId = bed(ward, bedStatus);

            allocate(ward.token(), inpatientId, bedId)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("INP_012"));

            assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", bedId)).isEqualTo(bedStatus);
        }
        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("INITIALIZED");
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ?", inpatientId)).isZero();
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    @Test
    @DisplayName("Unknown bed is INP_010, a bed of another department INP_014, a record of another department INP_006")
    void scopeRefusals() throws Exception {
        Ward ward = ward();
        Ward other = ward();
        String inpatientId = waitingPatient(ward);

        allocate(ward.token(), inpatientId, "Bed-NONE").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_010"));
        allocate(ward.token(), inpatientId, bed(other, "AVAILABLE")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INP_014"));
        allocate(other.token(), inpatientId, bed(other, "AVAILABLE")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_006"));
        allocate(ward.token(), "BA-NONE", bed(ward, "AVAILABLE")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_006"));

        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("INITIALIZED");
        assertThat(auditLogRepository.findAll()
                .stream().filter(entry -> "bed_usage_history".equals(entry.getDataEntity())).count()).isEqualTo(4);
    }

    @Test
    @DisplayName("A patient who already has a bed is refused with INP_013 when asking for another")
    void patientAlreadyHasABed() throws Exception {
        Ward ward = ward();
        String first = bed(ward, "AVAILABLE");
        String second = bed(ward, "AVAILABLE");
        String inpatientId = waitingPatient(ward);
        allocate(ward.token(), inpatientId, first).andExpect(status().isCreated());

        allocate(ward.token(), inpatientId, second)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INP_013"));

        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", second)).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("Only nurses and doctors give a bed")
    void otherRolesAreRefused() throws Exception {
        Ward ward = ward();
        String token = jwtTokenService.issueAccessToken("usr_" + UUID.randomUUID(), "ADMIN",
                "ses_" + UUID.randomUUID(), List.of(ward.departmentCode()));

        allocate(token, waitingPatient(ward), bed(ward, "AVAILABLE")).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // The free beds
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The free beds are those of the department of the patient: no bed in use, in maintenance or of another ward")
    void listsFreeBeds() throws Exception {
        Ward ward = ward();
        Ward other = ward();
        String free = bed(ward, "AVAILABLE");
        bed(ward, "OCCUPIED");
        bed(ward, "MAINTENANCE");
        bed(ward, "PENDING_DISINFECTION");
        bed(other, "AVAILABLE");

        mockMvc.perform(get("/api/v1/beds/available").param("inpatientId", waitingPatient(ward))
                        .header("Authorization", "Bearer " + ward.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[*].bedId", contains(free)))
                .andExpect(jsonPath("$.data[0].cardStatus").value("EMPTY"));
    }

    @Test
    @DisplayName("With no free bed the answer is an empty list, and a record of another ward is not found")
    void noFreeBedAndForeignRecord() throws Exception {
        Ward ward = ward();
        Ward other = ward();
        bed(ward, "OCCUPIED");
        String inpatientId = waitingPatient(ward);

        mockMvc.perform(get("/api/v1/beds/available").param("inpatientId", inpatientId)
                        .header("Authorization", "Bearer " + ward.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/v1/beds/available").param("inpatientId", inpatientId)
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_006"));
    }

    // ------------------------------------------------------------------
    // Races
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Two nurses give the same bed to two patients at once: one wins, the other gets INP_012")
    void sameBedTwoPatients() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String firstPatient = waitingPatient(ward);
        String secondPatient = waitingPatient(ward);

        List<MvcResult> results = inParallel(
                () -> allocate(ward.token(), firstPatient, bedId).andReturn(),
                () -> allocate(ward.token(), secondPatient, bedId).andReturn());

        assertThat(results).extracting(result -> result.getResponse().getStatus()).containsExactlyInAnyOrder(201, 409);
        assertThat(results.stream().map(BedAllocationIntegrationTest::bodyOf).filter(body -> body.contains("INP_012"))
                .count()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE bed_id = ? AND end_time IS NULL", bedId))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE current_bed_id = ?", bedId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE status = 'UNDER_TREATMENT' "
                + "AND current_bed_id = ?", bedId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE status = 'INITIALIZED' "
                + "AND current_bed_id IS NULL AND admission_date_time IS NULL AND inpatient_id IN ('"
                + firstPatient + "', '" + secondPatient + "')")).isEqualTo(1);
    }

    @Test
    @DisplayName("Two nurses give two beds to the same patient at once: one wins, the other gets INP_013")
    void samePatientTwoBeds() throws Exception {
        Ward ward = ward();
        String firstBed = bed(ward, "AVAILABLE");
        String secondBed = bed(ward, "AVAILABLE");
        String inpatientId = waitingPatient(ward);

        List<MvcResult> results = inParallel(
                () -> allocate(ward.token(), inpatientId, firstBed).andReturn(),
                () -> allocate(ward.token(), inpatientId, secondBed).andReturn());

        assertThat(results).extracting(result -> result.getResponse().getStatus()).containsExactlyInAnyOrder(201, 409);
        assertThat(results.stream().map(BedAllocationIntegrationTest::bodyOf).filter(body -> body.contains("INP_013"))
                .count()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ? AND end_time IS NULL",
                inpatientId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed WHERE bed_status = 'OCCUPIED' AND bed_id IN ('"
                + firstBed + "', '" + secondBed + "')")).isEqualTo(1);
    }

    @Test
    @DisplayName("Many nurses and many beds at once: every patient has at most one bed and every bed at most one patient")
    void manyAtOnce() throws Exception {
        Ward ward = ward();
        List<String> beds = new ArrayList<>();
        List<String> patients = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            beds.add(bed(ward, "AVAILABLE"));
            patients.add(waitingPatient(ward));
        }
        List<Callable<MvcResult>> requests = new ArrayList<>();
        for (String patient : patients) {
            for (String bed : beds) {
                requests.add(() -> allocate(ward.token(), patient, bed).andReturn());
            }
        }

        List<MvcResult> results = inParallel(requests.toArray(new Callable[0]));

        assertThat(results.stream().filter(result -> result.getResponse().getStatus() == 201).count()).isEqualTo(4);
        assertThat(results).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isIn(200, 201, 409));
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE end_time IS NULL")).isEqualTo(4);
        assertThat(count("SELECT count(*) FROM bed WHERE bed_status = 'OCCUPIED'")).isEqualTo(4);
        assertThat(count("SELECT count(DISTINCT current_bed_id) FROM inpatient_record WHERE status = 'UNDER_TREATMENT'"))
                .isEqualTo(4);
    }

    // ------------------------------------------------------------------
    // Rollback
    // ------------------------------------------------------------------

    @Test
    @DisplayName("When the history cannot be saved nothing is left behind: bed free, patient waiting, nothing sent")
    void rollbackLeavesNothing() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String inpatientId = waitingPatient(ward);
        doThrow(new IllegalStateException("history table is down")).when(statusHistoryRepository).save(any());

        allocate(ward.token(), inpatientId, bedId).andExpect(status().is5xxServerError());

        assertThat(text("SELECT bed_status FROM bed WHERE bed_id = ?", bedId)).isEqualTo("AVAILABLE");
        assertThat(text("SELECT status FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isEqualTo("INITIALIZED");
        assertThat(count("SELECT count(*) FROM inpatient_record WHERE inpatient_id = ? AND current_bed_id IS NULL "
                + "AND admission_date_time IS NULL", inpatientId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bed_usage_history WHERE inpatient_id = ?", inpatientId)).isZero();
        verify(alertPublisher, never()).publishBedUpdated(any());
    }

    // ------------------------------------------------------------------
    // What the database refuses by itself
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The database keeps the date of admission, one open stay per bed and per patient, and a record with a date")
    void databaseGuards() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "AVAILABLE");
        String otherBed = bed(ward, "AVAILABLE");
        String inpatientId = waitingPatient(ward);
        String otherPatient = waitingPatient(ward);
        allocate(ward.token(), inpatientId, bedId).andExpect(status().isCreated());

        assertThatThrownBy(() -> jdbc.update("UPDATE inpatient_record SET admission_date_time = now() "
                + "WHERE inpatient_id = ?", inpatientId)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("cannot be changed once set");
        assertThatThrownBy(() -> jdbc.update("UPDATE inpatient_record SET admission_date_time = NULL "
                + "WHERE inpatient_id = ?", inpatientId)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO bed_usage_history (history_id, inpatient_id, bed_id) "
                + "VALUES (?, ?, ?)", "bu_" + UUID.randomUUID(), otherPatient, bedId))
                .hasMessageContaining("uq_bed_usage_one_open_per_bed");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO bed_usage_history (history_id, inpatient_id, bed_id) "
                + "VALUES (?, ?, ?)", "bu_" + UUID.randomUUID(), inpatientId, otherBed))
                .hasMessageContaining("uq_bed_usage_one_open_per_inpatient");
        assertThatThrownBy(() -> jdbc.update("UPDATE inpatient_record SET status = 'UNDER_TREATMENT' "
                + "WHERE inpatient_id = ?", otherPatient)).hasMessageContaining("chk_inpatient_admitted_has_date");
        assertThatThrownBy(() -> jdbc.update("UPDATE bed_usage_history SET transfer_reason = 'Chuyển giường' "
                + "WHERE inpatient_id = ?", inpatientId)).hasMessageContaining("chk_bed_usage_transfer_reason");
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private ResultActions allocate(String token, String inpatientId, String bedId) throws Exception {
        return mockMvc.perform(post("/api/v1/inpatient-records/" + inpatientId + "/bed-allocation")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"bedId\": \"" + bedId + "\"}"));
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
