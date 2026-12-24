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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The queue of patients waiting for a bed over HTTP, against a real PostgreSQL: who is listed, in which order, whose
 * departments a caller sees, and the whole way from an admission to the queue.
 */
class InpatientQueueIntegrationTest extends AbstractIntegrationTest {

    private static final String WARD = "DEP_INPATIENT";
    private static final String OTHER_WARD = "DEP_CARDIOLOGY";
    private static final String QUEUE_URL = "/api/v1/inpatient-records/queue";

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
    // Who is listed, in which order
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Only the records waiting for a bed are listed, the ones waiting longest first")
    void listsOnlyWaitingRecordsOldestFirst() throws Exception {
        Staff nurse = staff("NURSE", WARD);
        Staff doctor = staff("DOCTOR", WARD);
        Instant now = Instant.now();
        admission("BA-26-0003", WARD, "INITIALIZED", now.minus(30, ChronoUnit.MINUTES), doctor);
        admission("BA-26-0001", WARD, "INITIALIZED", now.minus(5, ChronoUnit.HOURS), doctor);
        admission("BA-26-0002", WARD, "INITIALIZED", now.minus(2, ChronoUnit.HOURS), doctor);
        admission("BA-26-0004", WARD, "UNDER_TREATMENT", now.minus(9, ChronoUnit.HOURS), doctor);
        admission("BA-26-0005", WARD, "DISCHARGED", now.minus(30, ChronoUnit.DAYS), doctor);

        queue(nurse, "")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].inpatientId").value("BA-26-0001"))
                .andExpect(jsonPath("$.data[1].inpatientId").value("BA-26-0002"))
                .andExpect(jsonPath("$.data[2].inpatientId").value("BA-26-0003"))
                .andExpect(jsonPath("$.data[0].waitingMinutes").value(greaterThanOrEqualTo(299)))
                .andExpect(jsonPath("$.data[0].attendingDoctor.staffId").value(doctor.staffId()))
                .andExpect(jsonPath("$.data[0].departmentCode").value(WARD))
                .andExpect(jsonPath("$.pagination.totalElements").value(3));
    }

    @Test
    @DisplayName("A caller sees only the departments of their token; asking for another is refused with ENC_005")
    void callerSeesOwnDepartmentsOnly() throws Exception {
        Staff nurse = staff("NURSE", WARD);
        Staff both = staff("DOCTOR", WARD, OTHER_WARD);
        Staff doctor = staff("DOCTOR", WARD);
        admission("BA-26-0001", WARD, "INITIALIZED", Instant.now().minusSeconds(600), doctor);
        admission("BA-26-0002", OTHER_WARD, "INITIALIZED", Instant.now().minusSeconds(300), doctor);

        queue(nurse, "").andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].inpatientId").value("BA-26-0001"));
        queue(both, "").andExpect(jsonPath("$.data.length()").value(2));
        queue(both, "?department=" + OTHER_WARD).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].inpatientId").value("BA-26-0002"));
        queue(nurse, "?department=" + OTHER_WARD)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("ENC_005"));
    }

    @Test
    @DisplayName("The queue is paged: the second page holds the rest and the total counts every waiting record")
    void queueIsPaged() throws Exception {
        Staff nurse = staff("NURSE", WARD);
        Staff doctor = staff("DOCTOR", WARD);
        for (int number = 1; number <= 5; number++) {
            admission("BA-26-000" + number, WARD, "INITIALIZED", Instant.now().minusSeconds(1000L - number), doctor);
        }

        queue(nurse, "?page=1&size=2")
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].inpatientId").value("BA-26-0003"))
                .andExpect(jsonPath("$.pagination.totalElements").value(5))
                .andExpect(jsonPath("$.pagination.totalPages").value(3))
                .andExpect(jsonPath("$.pagination.hasNext").value(true));
        queue(nurse, "?size=101").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A record without an ICD-10 code, created before it was required, is still listed")
    void recordWithoutDiagnosisCodeIsListed() throws Exception {
        Staff nurse = staff("NURSE", WARD);
        Staff doctor = staff("DOCTOR", WARD);
        admission("BA-26-0001", WARD, "INITIALIZED", Instant.now().minusSeconds(60), doctor);

        queue(nurse, "").andExpect(jsonPath("$.data[0].icd10Code").doesNotExist());
    }

    // ------------------------------------------------------------------
    // Who may read, and what is traced
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Roles other than nurse and doctor are refused, and so is a request without a token")
    void otherRolesAreRefused() throws Exception {
        for (String role : List.of("RECEPTIONIST", "PARACLINICAL_TECHNICIAN", "ADMIN")) {
            queue(staff(role, WARD), "").andExpect(status().isForbidden());
        }
        mockMvc.perform(get(QUEUE_URL)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A read is traced with the departments and the number of rows, and a refused one as a failure")
    void readsAreTraced() throws Exception {
        Staff nurse = staff("NURSE", WARD);
        Staff doctor = staff("DOCTOR", WARD);
        admission("BA-26-0001", WARD, "INITIALIZED", Instant.now().minusSeconds(60), doctor);

        queue(nurse, "").andExpect(status().isOk());
        queue(nurse, "?department=" + OTHER_WARD).andExpect(status().isForbidden());

        List<SystemAuditLog> trail = auditLogRepository.findAll().stream()
                .filter(entry -> "VIEW".equals(entry.getActionType())
                        && "inpatient_record.queue".equals(entry.getDataEntity()))
                .toList();
        assertThat(trail).extracting(SystemAuditLog::getOutcome).containsExactlyInAnyOrder("SUCCESS", "FAILURE");
        assertThat(trail).allSatisfy(entry -> assertThat(entry.getChangeDiff())
                .doesNotContain("BA-26-0001").doesNotContain("Test Patient"));
    }

    // ------------------------------------------------------------------
    // From the admission to the queue
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A patient admitted by a doctor shows up in the queue of the department, waiting for a bed")
    void admittedPatientJoinsTheQueue() throws Exception {
        Staff examiner = staff("DOCTOR", WARD);
        Staff attending = staff("DOCTOR", WARD);
        Staff nurse = staff("NURSE", WARD);
        String patientId = newPatient();
        String encounterId = newExaminedEncounter(patientId, examiner);
        queue(nurse, "").andExpect(jsonPath("$.data.length()").value(0));

        mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/admission")
                        .header("Authorization", "Bearer " + examiner.token())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"treatmentDepartmentCode\":\"" + WARD + "\",\"attendingDoctorId\":\""
                                + attending.staffId() + "\",\"admissionDiagnosis\":\"Viêm phổi cộng đồng\","
                                + "\"icd10Code\":\"J18\"}"))
                .andExpect(status().isCreated());

        queue(nurse, "")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].patientId").value(patientId))
                .andExpect(jsonPath("$.data[0].patientFullName").value("Test Patient"))
                .andExpect(jsonPath("$.data[0].admissionDiagnosis").value("Viêm phổi cộng đồng"))
                .andExpect(jsonPath("$.data[0].icd10Code").value("J18"))
                .andExpect(jsonPath("$.data[0].attendingDoctor.staffId").value(attending.staffId()))
                .andExpect(jsonPath("$.data[0].waitingMinutes").value(0));
    }

    // ------------------------------------------------------------------
    // Requests and data
    // ------------------------------------------------------------------

    private ResultActions queue(Staff who, String query) throws Exception {
        return mockMvc.perform(get(QUEUE_URL + query).header("Authorization", "Bearer " + who.token()));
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

    /** A patient with a health record, and an inpatient record of the status in the department. */
    private void admission(String inpatientId, String departmentCode, String status, Instant indicatedAt,
                           Staff attending) {
        String patientId = newPatient();
        ensureDepartment(departmentCode);
        // a record still waiting for a bed has not been admitted to a ward yet
        Timestamp admittedAt = "INITIALIZED".equals(status) ? null : Timestamp.from(indicatedAt);
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, indicated_at, admission_date_time, "
                        + "admitting_department_code, admission_diagnosis, status, attending_doctor_id, "
                        + "discharge_date_time) VALUES (?, ?, ?, ?, ?, 'Viêm phổi', ?, ?, "
                        + "CASE WHEN ? = 'DISCHARGED' THEN now() END)",
                inpatientId, "rec_" + patientId, Timestamp.from(indicatedAt), admittedAt, departmentCode, status,
                attending.staffId(), status);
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

    /** A visit in progress with its symptoms and a final diagnosis, so that it can be closed by an admission. */
    private String newExaminedEncounter(String patientId, Staff examiner) {
        String encounterId = "enc_" + UUID.randomUUID();
        inTransaction(() -> {
            for (String[] diagnosis : new String[][]{{"I10", "Bệnh tăng huyết áp vô căn (nguyên phát)"},
                    {"J18", "Viêm phổi, không xác định"}}) {
                if (entityManager.find(Icd10Diagnosis.class, diagnosis[0]) == null) {
                    entityManager.persist(Icd10Diagnosis.builder().icd10Code(diagnosis[0])
                            .diseaseNameVi(diagnosis[1]).build());
                }
            }
            entityManager.persist(ClinicalEncounter.builder().encounterId(encounterId)
                    .patient(entityManager.getReference(Patient.class, patientId))
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .doctor(entityManager.getReference(MedicalStaff.class, examiner.staffId()))
                    .chiefComplaint("Sốt cao, ho").status("IN_PROGRESS")
                    .clinicalSymptoms("Ho, sốt 39 độ, khó thở")
                    .finalDiagnosis(entityManager.getReference(Icd10Diagnosis.class, "I10")).build());
            return null;
        });
        return encounterId;
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }
}
