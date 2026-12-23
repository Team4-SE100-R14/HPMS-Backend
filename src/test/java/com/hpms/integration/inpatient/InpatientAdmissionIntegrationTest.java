package com.hpms.integration.inpatient;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.security.token.JwtTokenService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Admitting a patient from a visit over HTTP, against a real PostgreSQL with the Flyway migrations and the triggers:
 * what is written, what a failure leaves behind, the refusals, and the retries and races of the same request.
 */
class InpatientAdmissionIntegrationTest extends AbstractIntegrationTest {

    private static final String WARD_CODE = "DEP_INPATIENT";
    private static final String DIAGNOSIS = "Viêm phổi cộng đồng mức độ vừa";
    private static final String ADMISSION_CODE_PATTERN = "BA-\\d{2}-0001";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private ClinicalEncounterRepository encounterRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper objectMapper;

    // ------------------------------------------------------------------
    // What an admission writes
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Admitting closes the visit and leaves the patient waiting for a bed, with both changes audited")
    void admissionClosesTheVisitAndQueuesThePatient() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String patientId = newPatient();
        String encounterId = newEncounter(patientId, examiner, "IN_PROGRESS", true);

        String body = admit(examiner, encounterId, requestBody(attending), UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.status").value("INITIALIZED"))
                .andExpect(jsonPath("$.data.patientId").value(patientId))
                .andExpect(jsonPath("$.data.treatmentDepartmentCode").value(WARD_CODE))
                .andExpect(jsonPath("$.data.attendingDoctor.staffId").value(attending.staffId()))
                .andExpect(jsonPath("$.data.icd10.icd10Code").value("J18"))
                .andExpect(jsonPath("$.data.sourceEncounter.status").value("COMPLETED"))
                .andReturn().getResponse().getContentAsString();
        String inpatientId = objectMapper.readTree(body).path("data").path("inpatientId").asString();
        assertThat(inpatientId).matches(ADMISSION_CODE_PATTERN);

        Map<String, Object> record = jdbc.queryForMap("SELECT * FROM inpatient_record WHERE inpatient_id = ?",
                inpatientId);
        assertThat(record.get("status")).isEqualTo("INITIALIZED");
        assertThat(record.get("record_id")).isEqualTo("rec_" + patientId);
        assertThat(record.get("source_encounter_id")).isEqualTo(encounterId);
        assertThat(record.get("admitting_department_code")).isEqualTo(WARD_CODE);
        assertThat(record.get("attending_doctor_id")).isEqualTo(attending.staffId());
        assertThat(record.get("admission_diagnosis")).isEqualTo(DIAGNOSIS);
        assertThat(record.get("icd10_code")).isEqualTo("J18");
        assertThat(record.get("current_bed_id")).isNull();
        assertThat(record.get("discharge_date_time")).isNull();

        ClinicalEncounter visit = encounterRepository.findById(encounterId).orElseThrow();
        assertThat(visit.getStatus()).isEqualTo("COMPLETED");
        assertThat(visit.getIsLocked()).isTrue();
        assertThat(visit.getCompletionTime()).isNotNull();
        assertThat(visit.getLockedAt()).isNotNull();
        assertThat(visit.getTreatmentConclusion()).startsWith("Chỉ định nhập viện, bệnh án " + inpatientId);
        assertThat(visit.getDisposition()).isEqualTo("INPATIENT_ADMISSION");

        List<SystemAuditLog> admissionTrail = audits("ADD", inpatientId);
        assertThat(admissionTrail).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains("INITIALIZED", attending.staffId(), encounterId)
                    .doesNotContain("Viêm phổi");
        });
        assertThat(audits("LOCK", encounterId)).singleElement()
                .satisfies(entry -> assertThat(entry.getOutcome()).isEqualTo("SUCCESS"));
    }

    @Test
    @DisplayName("A doctor of the department by its listing, or by his profile, may be in charge")
    void doctorOfTheDepartmentByListingOrByProfile() throws Exception {
        Staff examiner = doctor();
        Staff listed = wardDoctor();
        Staff byProfile = doctorWithProfileDepartment();

        for (Staff attending : List.of(listed, byProfile)) {
            String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);
            admit(examiner, encounterId, requestBody(attending), UUID.randomUUID().toString())
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.attendingDoctor.staffId").value(attending.staffId()));
        }
    }

    @Test
    @DisplayName("A patient discharged from an earlier stay can be admitted again")
    void patientDischargedBeforeCanBeAdmittedAgain() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String patientId = newPatient();
        insertInpatientRecord("BA-25-0001", patientId, "DISCHARGED", attending);
        String encounterId = newEncounter(patientId, examiner, "IN_PROGRESS", true);

        admit(examiner, encounterId, requestBody(attending), UUID.randomUUID().toString())
                .andExpect(status().isCreated());

        assertThat(count("SELECT count(*) FROM inpatient_record WHERE record_id = ?", "rec_" + patientId))
                .isEqualTo(2);
    }

    // ------------------------------------------------------------------
    // What a failure leaves behind
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A failure after the record is written rolls everything back: no record, the visit open, no code spent")
    void failureRollsEverythingBack() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);
        jdbc.execute("CREATE OR REPLACE FUNCTION test_refuse_completion() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'completion refused by the test'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER trg_test_refuse_completion BEFORE UPDATE ON clinical_encounter "
                + "FOR EACH ROW WHEN (NEW.status = 'COMPLETED') EXECUTE FUNCTION test_refuse_completion()");
        try {
            admit(examiner, encounterId, requestBody(attending), UUID.randomUUID().toString())
                    .andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("DROP TRIGGER trg_test_refuse_completion ON clinical_encounter");
            jdbc.execute("DROP FUNCTION test_refuse_completion()");
        }

        assertThat(count("SELECT count(*) FROM inpatient_record")).isZero();
        ClinicalEncounter visit = encounterRepository.findById(encounterId).orElseThrow();
        assertThat(visit.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(visit.getIsLocked()).isFalse();
        assertThat(visit.getTreatmentConclusion()).isNull();
        assertThat(visit.getDisposition()).isNull();
        assertThat(count("SELECT coalesce(max(last_value), 0) FROM code_sequence WHERE sequence_key LIKE 'BA-%'"))
                .isZero();
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A patient with an open record is refused with INP_001, the visit stays open and the refusal is audited")
    void patientWithOpenAdmissionIsRefused() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();

        for (String openStatus : List.of("INITIALIZED", "UNDER_TREATMENT")) {
            String patientId = newPatient();
            insertInpatientRecord("BA-25-" + openStatus.length(), patientId, openStatus, attending);
            String encounterId = newEncounter(patientId, examiner, "IN_PROGRESS", true);

            admit(examiner, encounterId, requestBody(attending), UUID.randomUUID().toString())
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("INP_001"));

            assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
            assertThat(audits("ADD", encounterId)).singleElement().satisfies(entry -> {
                assertThat(entry.getOutcome()).isEqualTo("FAILURE");
                assertThat(entry.getChangeDiff()).contains("INP_001");
            });
        }
    }

    @Test
    @DisplayName("A department that is not for inpatients, a doctor of another department and an unknown ICD-10 code are refused")
    void invalidChoicesAreRefused() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        Staff elsewhere = doctorWithProfileDepartment("DEP_OUTPATIENT", "OUTPATIENT");
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);

        admit(examiner, encounterId, requestBody("DEP_OUTPATIENT", elsewhere.staffId(), "J18"), keyOf())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_002"));
        admit(examiner, encounterId, requestBody("DEP_UNKNOWN", attending.staffId(), "J18"), keyOf())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_002"));
        admit(examiner, encounterId, requestBody(WARD_CODE, elsewhere.staffId(), "J18"), keyOf())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_003"));
        admit(examiner, encounterId, requestBody(WARD_CODE, "NV-NOBODY", "J18"), keyOf())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_003"));
        admit(examiner, encounterId, requestBody(WARD_CODE, attending.staffId(), "Z99"), keyOf())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("CLI_003"));

        assertThat(encounterRepository.findById(encounterId).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(count("SELECT count(*) FROM inpatient_record")).isZero();
    }

    @Test
    @DisplayName("A doctor whose account is disabled cannot be in charge")
    void disabledDoctorCannotBeInCharge() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        jdbc.update("UPDATE user_account SET is_active = FALSE WHERE user_id = ?", attending.user().getUserId());
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);

        admit(examiner, encounterId, requestBody(attending), keyOf())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_003"));
    }

    @Test
    @DisplayName("Only the examining doctor may admit, and only a doctor")
    void onlyTheExaminingDoctorMayAdmit() throws Exception {
        Staff examiner = doctor();
        Staff otherDoctor = doctor();
        Staff attending = wardDoctor();
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);

        admit(otherDoctor, encounterId, requestBody(attending), keyOf())
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLI_004"));
        Staff nurse = staff("NURSE");
        admit(nurse, encounterId, requestBody(attending), keyOf()).andExpect(status().isForbidden());

        assertThat(count("SELECT count(*) FROM inpatient_record")).isZero();
    }

    @Test
    @DisplayName("A visit that is not ready is refused: waiting, awaiting results, no symptoms, no final diagnosis")
    void visitNotReady() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();

        String waiting = newEncounter(newPatient(), null, "WAITING", false);
        admit(examiner, waiting, requestBody(attending), keyOf())
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLI_004"));

        String awaitingResults = newEncounter(newPatient(), examiner, "AWAITING_LAB", true);
        admit(examiner, awaitingResults, requestBody(attending), keyOf())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLI_006"));

        String notExamined = newEncounter(newPatient(), examiner, "IN_PROGRESS", false);
        admit(examiner, notExamined, requestBody(attending), keyOf())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("CLI_007"));

        String unknown = "PK-UNKNOWN";
        admit(examiner, unknown, requestBody(attending), keyOf())
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLI_001"));

        assertThat(count("SELECT count(*) FROM inpatient_record")).isZero();
    }

    @Test
    @DisplayName("A key that is missing or malformed is refused with CLI_011")
    void keyMissingOrMalformed() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);

        admit(examiner, encounterId, requestBody(attending), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("CLI_011"));
        admit(examiner, encounterId, requestBody(attending), "short")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("CLI_011"));

        assertThat(count("SELECT count(*) FROM inpatient_record")).isZero();
    }

    // ------------------------------------------------------------------
    // Retries and races
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same request sent again returns the first record; the same key with other content is 422")
    void retryAndKeyReuse() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);
        String key = keyOf();
        String firstBody = admit(examiner, encounterId, requestBody(attending), key)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String inpatientId = objectMapper.readTree(firstBody).path("data").path("inpatientId").asString();

        admit(examiner, encounterId, requestBody(attending), key)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.inpatientId").value(inpatientId));
        admit(examiner, encounterId, requestBody(WARD_CODE, attending.staffId(), "J18", "Một chẩn đoán khác hẳn"), key)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_004"));

        assertThat(count("SELECT count(*) FROM inpatient_record")).isEqualTo(1);
        assertThat(audits("ADD", inpatientId)).hasSize(1);
        assertThat(count("SELECT max(last_value) FROM code_sequence WHERE sequence_key LIKE 'BA-%'")).isEqualTo(1);
    }

    @Test
    @DisplayName("Two admissions of one visit with different keys: one succeeds, the other finds the visit closed")
    void twoAdmissionsOfOneVisit() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);

        List<Integer> statuses = inParallel(2, () -> admit(examiner, encounterId, requestBody(attending), keyOf())
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(count("SELECT count(*) FROM inpatient_record")).isEqualTo(1);
    }

    @Test
    @DisplayName("The same request five times at once creates one record, answers the others as retries, spends one code")
    void identicalRequestsAtOnceCreateOneRecord() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String encounterId = newEncounter(newPatient(), examiner, "IN_PROGRESS", true);
        String key = keyOf();

        List<Integer> statuses = inParallel(5, () -> admit(examiner, encounterId, requestBody(attending), key)
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(201, 200);
        assertThat(statuses.stream().filter(code -> code == 201).count()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM inpatient_record")).isEqualTo(1);
        assertThat(count("SELECT max(last_value) FROM code_sequence WHERE sequence_key LIKE 'BA-%'")).isEqualTo(1);
        assertThat(audits("LOCK", encounterId)).hasSize(1);
    }

    @Test
    @DisplayName("Two visits of one patient admitted at once: one record only, the other visit stays open")
    void twoVisitsOfOnePatient() throws Exception {
        Staff examiner = doctor();
        Staff attending = wardDoctor();
        String patientId = newPatient();
        // one open visit per patient is the rule, so the second visit is made after the first was closed
        String firstVisit = newEncounter(patientId, examiner, "IN_PROGRESS", true);
        jdbc.update("UPDATE clinical_encounter SET status = 'COMPLETED', is_locked = TRUE, completion_time = now(), "
                + "locked_at = now() WHERE encounter_id = ?", firstVisit);
        String secondVisit = newEncounter(patientId, examiner, "IN_PROGRESS", true);
        insertInpatientRecord("BA-26-5000", patientId, "UNDER_TREATMENT", attending);

        admit(examiner, secondVisit, requestBody(attending), keyOf())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("INP_001"));

        assertThat(encounterRepository.findById(secondVisit).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
    }

    // ------------------------------------------------------------------
    // Requests and data
    // ------------------------------------------------------------------

    private ResultActions admit(Staff who, String encounterId, String body, String key) throws Exception {
        var request = post("/api/v1/encounters/" + encounterId + "/admission")
                .header("Authorization", "Bearer " + who.token()).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mockMvc.perform(request);
    }

    private static String keyOf() {
        return UUID.randomUUID().toString();
    }

    private static String requestBody(Staff attending) {
        return requestBody(WARD_CODE, attending.staffId(), "J18");
    }

    private static String requestBody(String department, String doctorId, String icd10Code) {
        return requestBody(department, doctorId, icd10Code, DIAGNOSIS);
    }

    private static String requestBody(String department, String doctorId, String icd10Code, String diagnosis) {
        return "{\"treatmentDepartmentCode\":\"" + department + "\",\"attendingDoctorId\":\"" + doctorId
                + "\",\"admissionDiagnosis\":\"" + diagnosis + "\",\"icd10Code\":\"" + icd10Code + "\"}";
    }

    private record Staff(UserAccount user, MedicalStaff staff, String token) {
        String staffId() {
            return staff.getStaffId();
        }
    }

    private Staff staff(String role) {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
        MedicalStaff profile = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(user).fullName("Staff " + role)
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role(role).build());
        String token = jwtTokenService.issueAccessToken(user.getUserId(), role, "ses_" + UUID.randomUUID(), List.of());
        return new Staff(user, profile, token);
    }

    private Staff doctor() {
        return staff("DOCTOR");
    }

    /** A doctor listed in the inpatient department (the listing of departments of a staff member). */
    private Staff wardDoctor() {
        ensureDepartment(WARD_CODE, "INPATIENT");
        ensureDiagnosis("J18", "Viêm phổi, không xác định");
        Staff attending = staff("DOCTOR");
        jdbc.update("INSERT INTO staff_department (id, department_code, staff_id) VALUES (?, ?, ?)",
                "sd_" + UUID.randomUUID(), WARD_CODE, attending.staffId());
        return attending;
    }

    /** A doctor whose profile names the inpatient department and who has no listing. */
    private Staff doctorWithProfileDepartment() {
        return doctorWithProfileDepartment(WARD_CODE, "INPATIENT");
    }

    private Staff doctorWithProfileDepartment(String departmentCode, String departmentType) {
        ensureDepartment(departmentCode, departmentType);
        ensureDiagnosis("J18", "Viêm phổi, không xác định");
        Staff attending = staff("DOCTOR");
        jdbc.update("UPDATE medical_staff SET department_code = ? WHERE staff_id = ?", departmentCode,
                attending.staffId());
        return attending;
    }

    private void ensureDepartment(String code, String type) {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT DO NOTHING", code, "Khoa " + code, type, "INPATIENT".equals(type));
    }

    private void ensureDiagnosis(String code, String name) {
        inTransaction(() -> {
            if (entityManager.find(Icd10Diagnosis.class, code) == null) {
                entityManager.persist(Icd10Diagnosis.builder().icd10Code(code).diseaseNameVi(name).build());
            }
            return null;
        });
    }

    private String newPatient() {
        String patientId = "pat_" + UUID.randomUUID();
        inTransaction(() -> {
            Patient patient = Patient.builder().patientId(patientId).fullName("Test Patient")
                    .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE").phoneNumber("enc_" + UUID.randomUUID())
                    .address("2 Test Street").emergencyContactName("Test Contact")
                    .emergencyContactPhone("enc_" + UUID.randomUUID()).build();
            entityManager.persist(patient);
            entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build());
            return null;
        });
        return patientId;
    }

    /** A visit in the given status; {@code examined} gives it symptoms and a final ICD-10 diagnosis. */
    private String newEncounter(String patientId, Staff examiner, String status, boolean examined) {
        String encounterId = "enc_" + UUID.randomUUID();
        ensureDiagnosis("I10", "Bệnh tăng huyết áp vô căn (nguyên phát)");
        inTransaction(() -> {
            ClinicalEncounter.ClinicalEncounterBuilder builder = ClinicalEncounter.builder()
                    .encounterId(encounterId)
                    .patient(entityManager.getReference(Patient.class, patientId))
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .chiefComplaint("Sốt cao, ho").status(status);
            if (examiner != null) {
                builder.doctor(entityManager.getReference(MedicalStaff.class, examiner.staffId()));
            }
            if (examined) {
                builder.clinicalSymptoms("Ho, sốt 39 độ, khó thở")
                        .finalDiagnosis(entityManager.getReference(Icd10Diagnosis.class, "I10"));
            }
            entityManager.persist(builder.build());
            return null;
        });
        return encounterId;
    }

    private void insertInpatientRecord(String inpatientId, String patientId, String status, Staff attending) {
        ensureDepartment(WARD_CODE, "INPATIENT");
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, admitting_department_code, "
                        + "admission_diagnosis, status, attending_doctor_id, discharge_date_time) "
                        + "VALUES (?, ?, ?, 'Viêm phổi', ?, ?, CASE WHEN ? = 'DISCHARGED' THEN now() END)",
                inpatientId, "rec_" + patientId, WARD_CODE, status, attending.staffId(), status);
    }

    private List<SystemAuditLog> audits(String action, String targetId) {
        return auditLogRepository.findAll().stream()
                .filter(entry -> action.equals(entry.getActionType()) && targetId.equals(entry.getTargetId()))
                .toList();
    }

    private int count(String sql, Object... arguments) {
        Integer total = jdbc.queryForObject(sql, Integer.class, arguments);
        return total == null ? 0 : total;
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    /** Runs the call {@code copies} times at once and collects what each returned. */
    private static <T> List<T> inParallel(int copies, Callable<T> call) throws Exception {
        List<T> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(copies)) {
            for (Future<T> result : executor.invokeAll(Collections.nCopies(copies, call))) {
                results.add(result.get());
            }
        }
        return results;
    }
}
