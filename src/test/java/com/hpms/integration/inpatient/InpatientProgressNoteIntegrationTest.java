package com.hpms.integration.inpatient;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.token.JwtTokenService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The daily course of an inpatient record over HTTP, against a real PostgreSQL: who may chart and read, in which
 * state of the record, retries and the two requests that run at once, and what the database refuses by itself.
 */
class InpatientProgressNoteIntegrationTest extends AbstractIntegrationTest {

    private static final String WARD = "DEP_INPATIENT";
    private static final String OTHER_WARD = "DEP_CARDIOLOGY";
    private static final String NARRATIVE = "Bệnh nhân hết sốt, ho giảm, SpO2 96% khí phòng.";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    private record Staff(UserAccount user, MedicalStaff profile, String token) {
        String staffId() {
            return profile.getStaffId();
        }
    }

    // ------------------------------------------------------------------
    // Charting
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The doctor in charge charts a note: it is stored with the doctor and the server's time")
    void doctorInChargeCharts() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);

        chart(doctor, inpatientId, key(), body(NARRATIVE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.noteId").value(startsWith("PN-")))
                .andExpect(jsonPath("$.data.inpatientId").value(inpatientId))
                .andExpect(jsonPath("$.data.doctor.staffId").value(doctor.staffId()))
                .andExpect(jsonPath("$.data.assessment").value("Đáp ứng tốt với kháng sinh"))
                .andExpect(jsonPath("$.data.treatmentAdjustments").value("Giữ nguyên phác đồ"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM inpatient_progress_note WHERE inpatient_id = ?",
                Integer.class, inpatientId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT doctor_id FROM inpatient_progress_note", String.class))
                .isEqualTo(doctor.staffId());
    }

    @Test
    @DisplayName("Only the doctor in charge may chart: another doctor, a nurse and others are refused")
    void onlyTheDoctorInChargeCharts() throws Exception {
        Staff inCharge = staff("DOCTOR", WARD);
        Staff otherDoctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", inCharge);

        chart(otherDoctor, inpatientId, key(), body(NARRATIVE))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("INP_008"));
        for (String role : List.of("NURSE", "RECEPTIONIST", "PARACLINICAL_TECHNICIAN", "ADMIN")) {
            chart(staff(role, WARD), inpatientId, key(), body(NARRATIVE)).andExpect(status().isForbidden());
        }

        assertThat(noteCount()).isZero();
    }

    @Test
    @DisplayName("A record waiting for a bed or discharged takes no note: 409 with INP_007")
    void recordNotUnderTreatment() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String waiting = record("BA-26-0001", "INITIALIZED", doctor);
        String discharged = record("BA-26-0002", "DISCHARGED", doctor);

        for (String inpatientId : List.of(waiting, discharged)) {
            chart(doctor, inpatientId, key(), body(NARRATIVE))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("INP_007"));
        }

        assertThat(noteCount()).isZero();
    }

    @Test
    @DisplayName("An unknown record is 404 with INP_006")
    void unknownRecord() throws Exception {
        chart(staff("DOCTOR", WARD), "BA-26-9999", key(), body(NARRATIVE))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("INP_006"));
    }

    @Test
    @DisplayName("A narrative of 9 or 2001 characters, no key or a malformed key is refused, and nothing is stored")
    void invalidRequests() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);

        chart(doctor, inpatientId, key(), "{\"clinicalNarrative\":\"" + "a".repeat(9) + "\"}")
                .andExpect(status().isBadRequest());
        chart(doctor, inpatientId, key(), "{\"clinicalNarrative\":\"" + "a".repeat(2001) + "\"}")
                .andExpect(status().isBadRequest());
        chart(doctor, inpatientId, null, body(NARRATIVE))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("CLI_011"));
        chart(doctor, inpatientId, "too short", body(NARRATIVE))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("CLI_011"));

        assertThat(noteCount()).isZero();
    }

    @Test
    @DisplayName("A narrative of exactly 10 and exactly 2000 characters is accepted, padded with spaces it is trimmed")
    void narrativeBounds() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);

        chart(doctor, inpatientId, key(), "{\"clinicalNarrative\":\"" + "a".repeat(10) + "\"}")
                .andExpect(status().isCreated());
        chart(doctor, inpatientId, key(), "{\"clinicalNarrative\":\"" + "a".repeat(2000) + "\"}")
                .andExpect(status().isCreated());
        chart(doctor, inpatientId, key(), "{\"clinicalNarrative\":\"   " + "a".repeat(9) + "   \"}")
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------
    // Retries and the requests that run at once
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same request again is answered 200 with the first note, and only one note is stored")
    void retryIsReplayed() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);
        String key = key();

        chart(doctor, inpatientId, key, body(NARRATIVE)).andExpect(status().isCreated());
        chart(doctor, inpatientId, key, body(NARRATIVE))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));

        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("The same key with another content is refused with INP_009, and the first note is kept")
    void keyReusedForOtherContent() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);
        String key = key();

        chart(doctor, inpatientId, key, body(NARRATIVE)).andExpect(status().isCreated());
        chart(doctor, inpatientId, key, body("Bệnh nhân sốt trở lại, cần theo dõi thêm"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_009"));

        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Two identical requests at once store one note: one is 201, the other a replay")
    void identicalRequestsAtOnce() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);
        String key = key();

        List<Integer> statuses = runTogether(2, () -> chart(doctor, inpatientId, key, body(NARRATIVE))
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Several different notes at once are all stored, with different codes")
    void differentNotesAtOnce() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);

        List<Integer> statuses = runTogether(4, () -> chart(doctor, inpatientId, key(), body(NARRATIVE))
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(201);
        assertThat(jdbc.queryForList("SELECT DISTINCT note_id FROM inpatient_progress_note", String.class))
                .hasSize(4);
    }

    // ------------------------------------------------------------------
    // Reading the history
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The history lists the notes newest first, and a nurse of the department reads it")
    void historyNewestFirst() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        Staff nurse = staff("NURSE", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);
        note(inpatientId, "PN-26-0001", doctor, Instant.now().minusSeconds(7200), "Diễn biến buổi sáng, ổn định");
        note(inpatientId, "PN-26-0002", doctor, Instant.now().minusSeconds(60), "Diễn biến mới nhất, hết sốt");

        history(nurse, inpatientId, "")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].noteId").value("PN-26-0002"))
                .andExpect(jsonPath("$.data[1].noteId").value("PN-26-0001"))
                .andExpect(jsonPath("$.data[0].doctor.fullName").value("Staff DOCTOR"))
                .andExpect(jsonPath("$.pagination.totalElements").value(2));
        history(nurse, inpatientId, "?page=1&size=1")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].noteId").value("PN-26-0001"));
        history(nurse, inpatientId, "?size=101").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A discharged record keeps its notes readable")
    void dischargedRecordIsReadable() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);
        note(inpatientId, "PN-26-0001", doctor, Instant.now().minusSeconds(60), "Diễn biến trước khi xuất viện");
        jdbc.update("UPDATE inpatient_record SET status = 'DISCHARGED', discharge_date_time = now() "
                + "WHERE inpatient_id = ?", inpatientId);

        history(doctor, inpatientId, "").andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    @DisplayName("Someone of another department is answered as if the record did not exist, and others are refused")
    void historyIsScopedToTheDepartment() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);

        history(staff("NURSE", OTHER_WARD), inpatientId, "")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("INP_006"));
        history(staff("DOCTOR", OTHER_WARD), inpatientId, "").andExpect(status().isNotFound());
        for (String role : List.of("RECEPTIONIST", "PARACLINICAL_TECHNICIAN", "ADMIN")) {
            history(staff(role, WARD), inpatientId, "").andExpect(status().isForbidden());
        }
        mockMvc.perform(get(url(inpatientId))).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Charting and reading are traced with codes only, a refusal as a failure, never the note's text")
    void actionsAreTraced() throws Exception {
        Staff doctor = staff("DOCTOR", WARD);
        Staff outsider = staff("NURSE", OTHER_WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);

        chart(doctor, inpatientId, key(), body(NARRATIVE)).andExpect(status().isCreated());
        history(doctor, inpatientId, "").andExpect(status().isOk());
        history(outsider, inpatientId, "").andExpect(status().isNotFound());

        List<SystemAuditLog> trail = auditLogRepository.findAll().stream()
                .filter(entry -> "inpatient_progress_note".equals(entry.getDataEntity())).toList();
        assertThat(trail).extracting(SystemAuditLog::getActionType)
                .containsExactlyInAnyOrder("ADD", "VIEW", "VIEW");
        assertThat(trail).extracting(SystemAuditLog::getOutcome)
                .containsExactlyInAnyOrder("SUCCESS", "SUCCESS", "FAILURE");
        assertThat(trail).allSatisfy(entry -> assertThat(entry.getChangeDiff())
                .doesNotContain("hết sốt").doesNotContain("kháng sinh"));
    }

    // ------------------------------------------------------------------
    // What the database refuses by itself
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A note cannot be changed or deleted, not even by a statement sent straight to the database")
    void notesAreAppendOnly() {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);
        note(inpatientId, "PN-26-0001", doctor, Instant.now(), "Diễn biến không được sửa sau khi ghi");

        assertThatThrownBy(() -> jdbc.update("UPDATE inpatient_progress_note SET clinical_narrative = 'Đã bị sửa lại'"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM inpatient_progress_note"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM inpatient_record WHERE inpatient_id = ?", inpatientId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT clinical_narrative FROM inpatient_progress_note", String.class))
                .isEqualTo("Diễn biến không được sửa sau khi ghi");
    }

    @Test
    @DisplayName("A note for a record that is not under treatment is refused by the database")
    void noNoteForRecordNotUnderTreatment() {
        Staff doctor = staff("DOCTOR", WARD);
        String waiting = record("BA-26-0001", "INITIALIZED", doctor);
        String discharged = record("BA-26-0002", "DISCHARGED", doctor);

        for (String inpatientId : List.of(waiting, discharged)) {
            assertThatThrownBy(() -> note(inpatientId, "PN-26-" + UUID.randomUUID().toString().substring(0, 4),
                    doctor, Instant.now(), "Diễn biến không được phép ghi"))
                    .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("not under treatment");
        }
    }

    @Test
    @DisplayName("A narrative shorter than 10 characters or longer than 2000 is refused by the database")
    void narrativeLimitsAtTheDatabase() {
        Staff doctor = staff("DOCTOR", WARD);
        String inpatientId = record("BA-26-0058", "UNDER_TREATMENT", doctor);

        assertThatThrownBy(() -> note(inpatientId, "PN-26-0001", doctor, Instant.now(), "ngắn quá"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> note(inpatientId, "PN-26-0002", doctor, Instant.now(), "a".repeat(2001)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ------------------------------------------------------------------
    // Requests and data
    // ------------------------------------------------------------------

    private static String url(String inpatientId) {
        return "/api/v1/inpatient-records/" + inpatientId + "/progress-notes";
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static String body(String narrative) {
        return "{\"clinicalNarrative\":\"" + narrative + "\",\"assessment\":\"Đáp ứng tốt với kháng sinh\","
                + "\"examinationFindings\":\"Phổi phải còn ran ẩm nhẹ\","
                + "\"treatmentAdjustments\":\"Giữ nguyên phác đồ\"}";
    }

    private ResultActions chart(Staff who, String inpatientId, String idempotencyKey, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(url(inpatientId)).header("Authorization", "Bearer " + who.token())
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }

    private ResultActions history(Staff who, String inpatientId, String query) throws Exception {
        return mockMvc.perform(get(url(inpatientId) + query).header("Authorization", "Bearer " + who.token()));
    }

    /** Runs the work on this many threads released together, and returns what each one answered. */
    private static <T> List<T> runTogether(int threads, Callable<T> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> running = new ArrayList<>();
            for (int index = 0; index < threads; index++) {
                running.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return work.call();
                }));
            }
            ready.await();
            go.countDown();
            List<T> answers = new ArrayList<>();
            for (Future<T> one : running) {
                answers.add(one.get());
            }
            return answers;
        } finally {
            pool.shutdownNow();
        }
    }

    private int noteCount() {
        return jdbc.queryForObject("SELECT count(*) FROM inpatient_progress_note", Integer.class);
    }

    /** A staff member of the role, working in the departments, with a token that carries them. */
    private Staff staff(String role, String... departments) {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
        MedicalStaff profile = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(user).fullName("Staff " + role)
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role(role).build());
        for (String department : departments) {
            ensureDepartment(department);
            jdbc.update("INSERT INTO staff_department (id, department_code, staff_id) VALUES (?, ?, ?)",
                    "sd_" + UUID.randomUUID(), department, profile.getStaffId());
        }
        String token = jwtTokenService.issueAccessToken(user.getUserId(), role, "ses_" + UUID.randomUUID(),
                List.of(departments));
        return new Staff(user, profile, token);
    }

    private void ensureDepartment(String code) {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds) VALUES (?, ?, "
                + "'INPATIENT', TRUE) ON CONFLICT DO NOTHING", code, "Khoa " + code);
    }

    /** A patient with a health record, and an inpatient record of the status in the ward with this doctor in charge. */
    private String record(String inpatientId, String status, Staff doctorInCharge) {
        String patientId = newPatient();
        ensureDepartment(WARD);
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, admission_date_time, "
                        + "admitting_department_code, admission_diagnosis, status, attending_doctor_id, "
                        + "discharge_date_time) VALUES (?, ?, ?, ?, 'Viêm phổi', ?, ?, "
                        + "CASE WHEN ? = 'DISCHARGED' THEN now() END)",
                inpatientId, "rec_" + patientId, Timestamp.from(Instant.now().minusSeconds(86400)), WARD, status,
                doctorInCharge.staffId(), status);
        return inpatientId;
    }

    /** A note written straight into the table, the way the tests of the database rules need it. */
    private void note(String inpatientId, String noteId, Staff doctor, Instant writtenAt, String narrative) {
        jdbc.update("INSERT INTO inpatient_progress_note (note_id, inpatient_id, doctor_id, note_date_time, "
                        + "clinical_narrative) VALUES (?, ?, ?, ?, ?)",
                noteId, inpatientId, doctor.staffId(), Timestamp.from(writtenAt), narrative);
    }

    private String newPatient() {
        String patientId = "pat_" + UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Patient patient = Patient.builder().patientId(patientId).fullName("Test Patient")
                    .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE").phoneNumber("enc_" + UUID.randomUUID())
                    .address("2 Test Street").emergencyContactName("Test Contact")
                    .emergencyContactPhone("enc_" + UUID.randomUUID()).build();
            entityManager.persist(patient);
            entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build());
        });
        return patientId;
    }
}
