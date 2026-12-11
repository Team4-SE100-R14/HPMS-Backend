package com.hpms.integration.patient;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.service.security.token.TokenRevocationStore;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unmask end to end over HTTP (H2, full Spring context): real tokens, real PII encryption, real audit rows.
 */
class PatientUnmaskIntegrationTest extends AbstractIntegrationTest {

    // JUnit builds a new instance per test, so every test gets its own values. They must be unique because
    // the blind-index columns are UNIQUE in the real schema (Flyway), even where this H2 schema does not enforce it.
    private final String citizenId = "079" + randomDigits(9);
    private final String phone = "090" + randomDigits(7);
    private final String emergencyPhone = "091" + randomDigits(7);
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private TokenRevocationStore revocationStore;
    @Autowired private PiiProtector protector;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private PatientRepository patientRepository;
    @Autowired private ClinicalEncounterRepository encounterRepository;
    @Autowired private InpatientRecordRepository inpatientRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;

    // ------------------------------------------------------------------
    // Allowed
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A receptionist should get the plaintext, uncacheable, and the success should be audited without it")
    void receptionistUnmasks() throws Exception {
        String patientId = newPatient();
        Actor receptionist = actor("RECEPTIONIST");

        unmask(receptionist.token(), patientId, "CITIZEN_ID")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.attribute").value("CITIZEN_ID"))
                .andExpect(jsonPath("$.data.value").value(citizenId))
                .andExpect(jsonPath("$.data.displaySeconds").value(30));

        assertThat(unmaskAudits(patientId)).singleElement().satisfies(entry -> {
            assertThat(entry.getActionType()).isEqualTo("UNMASK");
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getDataEntity()).isEqualTo("patient");
            assertThat(entry.getChangeDiff()).contains("CITIZEN_ID");
            assertNoPlaintext(entry);
        });
    }

    @Test
    @DisplayName("Each of the three attributes should return its own value")
    void eachAttribute() throws Exception {
        String patientId = newPatient();
        String token = actor("RECEPTIONIST").token();

        unmask(token, patientId, "PHONE_NUMBER").andExpect(jsonPath("$.data.value").value(phone));
        unmask(token, patientId, "EMERGENCY_CONTACT_PHONE").andExpect(jsonPath("$.data.value").value(emergencyPhone));
        unmask(token, patientId, "CITIZEN_ID").andExpect(jsonPath("$.data.value").value(citizenId));
    }

    @Test
    @DisplayName("Revealing the same value twice should leave two separate audit entries")
    void everyViewIsAudited() throws Exception {
        String patientId = newPatient();
        String token = actor("RECEPTIONIST").token();

        unmask(token, patientId, "PHONE_NUMBER").andExpect(status().isOk());
        unmask(token, patientId, "PHONE_NUMBER").andExpect(status().isOk());

        assertThat(unmaskAudits(patientId)).hasSize(2).allSatisfy(entry ->
                assertThat(entry.getOutcome()).isEqualTo("SUCCESS"));
    }

    @Test
    @DisplayName("A doctor should be allowed only while the encounter is open")
    void doctorLosesAccessWhenEncounterIsLocked() throws Exception {
        String patientId = newPatient();
        Actor doctor = doctor();
        ClinicalEncounter encounter = newEncounter(patientId, doctor.staff());

        unmask(doctor.token(), patientId, "CITIZEN_ID")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.value").value(citizenId));

        // a locked encounter is a completed one: the database keeps the lock flag and the status together
        Instant signedAt = Instant.now();
        encounter.setStatus("IN_PROGRESS");
        encounterRepository.save(encounter);
        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);
        encounter.setCompletionTime(signedAt);
        encounter.setLockedAt(signedAt);
        encounterRepository.save(encounter);

        unmask(doctor.token(), patientId, "CITIZEN_ID")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_006"));
    }

    @Test
    @DisplayName("The attending doctor should be allowed only while the admission is under treatment")
    void attendingDoctorByAdmissionStatus() throws Exception {
        String patientId = newPatient();
        Actor doctor = doctor();
        InpatientRecord admission = newAdmission(patientId, doctor.staff(), "INITIALIZED");

        unmask(doctor.token(), patientId, "PHONE_NUMBER").andExpect(status().isForbidden());

        admission.setStatus("UNDER_TREATMENT");
        admission.setAdmissionDateTime(Instant.now()); // the patient was given a bed
        inpatientRepository.save(admission);
        unmask(doctor.token(), patientId, "PHONE_NUMBER")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.value").value(phone));

        admission.setStatus("DISCHARGED");
        inpatientRepository.save(admission);
        unmask(doctor.token(), patientId, "PHONE_NUMBER").andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Refused
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A doctor who is not treating this patient should be refused and the refusal audited")
    void unrelatedDoctorIsRefused() throws Exception {
        String patientId = newPatient();
        Actor treating = doctor();
        newEncounter(patientId, treating.staff());
        Actor other = doctor();

        unmask(other.token(), patientId, "CITIZEN_ID")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_006"))
                .andExpect(jsonPath("$.message")
                        .value("Bạn không có quyền xem thông tin định danh đầy đủ của bệnh nhân này."));

        assertThat(unmaskAudits(patientId)).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("FAILURE");
            assertThat(entry.getChangeDiff()).contains("NOT_AUTHORIZED");
            assertNoPlaintext(entry);
        });
    }

    @Test
    @DisplayName("Nurses, technicians, admins and patients should be refused even though they are authenticated")
    void otherRolesAreRefused() throws Exception {
        String patientId = newPatient();

        for (String role : List.of("NURSE", "PARACLINICAL_TECHNICIAN", "ADMIN", "PATIENT")) {
            unmask(actor(role).token(), patientId, "CITIZEN_ID")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("PAT_006"));
        }

        assertThat(unmaskAudits(patientId)).hasSize(4).allSatisfy(entry ->
                assertThat(entry.getOutcome()).isEqualTo("FAILURE"));
    }

    @Test
    @DisplayName("Requests without a full access token should be rejected before reaching the service")
    void requiresAnAccessToken() throws Exception {
        String patientId = newPatient();

        mockMvc.perform(post("/api/v1/patients/" + patientId + "/unmask")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attribute\":\"CITIZEN_ID\"}"))
                .andExpect(status().isUnauthorized());

        String mfaPending = jwtTokenService.issueMfaPendingToken(actor("RECEPTIONIST").user().getUserId(), "x");
        unmask(mfaPending, patientId, "CITIZEN_ID").andExpect(status().isForbidden());

        assertThat(unmaskAudits(patientId)).isEmpty();
    }

    @Test
    @DisplayName("A token whose session was revoked should no longer unmask")
    void revokedSessionIsRejected() throws Exception {
        String patientId = newPatient();
        Actor receptionist = actor("RECEPTIONIST");
        unmask(receptionist.token(), patientId, "CITIZEN_ID").andExpect(status().isOk());

        revocationStore.revokeSession(receptionist.sessionId(), Instant.now().plus(Duration.ofMinutes(15)));

        unmask(receptionist.token(), patientId, "CITIZEN_ID").andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------
    // Bad requests and missing data
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Unknown, missing or out-of-scope attributes should be rejected as bad requests")
    void rejectsBadAttributes() throws Exception {
        String patientId = newPatient();
        String token = actor("RECEPTIONIST").token();

        unmask(token, patientId, "NOT_A_FIELD").andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/patients/" + patientId + "/unmask")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));
        unmask(token, patientId, "HEALTH_INSURANCE_NUMBER")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_006"));
    }

    @Test
    @DisplayName("An unknown patient should be a 404 for someone allowed to look")
    void unknownPatient() throws Exception {
        unmask(actor("RECEPTIONIST").token(), "pat_does_not_exist", "CITIZEN_ID")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_001"));

        assertThat(unmaskAudits("pat_does_not_exist")).singleElement().satisfies(entry ->
                assertThat(entry.getChangeDiff()).contains("PATIENT_NOT_FOUND"));
    }

    @Test
    @DisplayName("A patient without a citizen id should answer PAT_007")
    void valueNotSet() throws Exception {
        String patientId = newPatient();
        Patient patient = patientRepository.findById(patientId).orElseThrow();
        patient.setCitizenId(null);
        patientRepository.save(patient);

        unmask(actor("RECEPTIONIST").token(), patientId, "CITIZEN_ID")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_007"));
    }

    @Test
    @DisplayName("Legacy plaintext that was never encrypted should give a generic error that leaks nothing")
    void undecryptableValue() throws Exception {
        String patientId = newPatient();
        Patient patient = patientRepository.findById(patientId).orElseThrow();
        patient.setCitizenId(citizenId); // stored as plaintext, as seed data is
        patientRepository.save(patient);

        String body = unmask(actor("RECEPTIONIST").token(), patientId, "CITIZEN_ID")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("PAT_008"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(citizenId);
        assertThat(unmaskAudits(patientId)).singleElement().satisfies(entry ->
                assertThat(entry.getChangeDiff()).contains("DECRYPTION_FAILED"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private record Actor(UserAccount user, MedicalStaff staff, String sessionId, String token) {
    }

    private ResultActions unmask(String token, String patientId, String attribute) throws Exception {
        return mockMvc.perform(post("/api/v1/patients/" + patientId + "/unmask")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attribute\":\"" + attribute + "\"}"));
    }

    private void assertNoPlaintext(SystemAuditLog entry) {
        assertThat(String.valueOf(entry.getChangeDiff()))
                .doesNotContain(citizenId, phone, emergencyPhone);
        assertThat(entry.toString()).doesNotContain(citizenId, phone, emergencyPhone);
    }

    private List<SystemAuditLog> unmaskAudits(String patientId) {
        return auditLogRepository.findAll().stream()
                .filter(entry -> "UNMASK".equals(entry.getActionType()) && patientId.equals(entry.getTargetId()))
                .toList();
    }

    private Actor actor(String role) {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
        String sessionId = "ses_" + UUID.randomUUID();
        return new Actor(user, null, sessionId,
                jwtTokenService.issueAccessToken(user.getUserId(), role, sessionId, List.of()));
    }

    /** A doctor with an account and a staff profile, so the service can tie the token to a staff code. */
    private Actor doctor() {
        Actor base = actor("DOCTOR");
        MedicalStaff staff = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(base.user()).fullName("Dr. Test")
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role("DOCTOR").build());
        return new Actor(base.user(), staff, base.sessionId(), base.token());
    }

    private static String randomDigits(int length) {
        StringBuilder digits = new StringBuilder();
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        for (int i = 0; i < length; i++) {
            digits.append(random.nextInt(10));
        }
        return digits.toString();
    }

    private String newPatient() {
        String patientId = "pat_" + UUID.randomUUID();
        Patient patient = patientRepository.save(Patient.builder()
                .patientId(patientId).fullName("Test Patient")
                .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE")
                .citizenId(protector.protect(PiiField.CITIZEN_ID, citizenId).ciphertext())
                .phoneNumber(protector.protect(PiiField.PHONE_NUMBER, phone).ciphertext())
                .address("2 Test Street").emergencyContactName("Test Contact")
                .emergencyContactPhone(protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, emergencyPhone).ciphertext())
                .build());
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build()));
        return patientId;
    }

    private ClinicalEncounter newEncounter(String patientId, MedicalStaff doctor) {
        return inTransaction(() -> {
            ClinicalEncounter encounter = ClinicalEncounter.builder()
                    .encounterId("enc_" + UUID.randomUUID())
                    .patient(entityManager.getReference(Patient.class, patientId))
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .doctor(entityManager.getReference(MedicalStaff.class, doctor.getStaffId()))
                    .chiefComplaint("Headache").build();
            entityManager.persist(encounter);
            return encounter;
        });
    }

    private InpatientRecord newAdmission(String patientId, MedicalStaff doctor, String status) {
        return inTransaction(() -> {
            Department department = Department.builder().departmentCode("dep_" + UUID.randomUUID())
                    .departmentName("Ward").departmentType("INPATIENT").build();
            entityManager.persist(department);
            InpatientRecord admission = InpatientRecord.builder()
                    .inpatientId("inp_" + UUID.randomUUID())
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .admittingDepartment(department).admissionDiagnosis("Pneumonia")
                    .attendingDoctor(entityManager.getReference(MedicalStaff.class, doctor.getStaffId()))
                    .status(status).admissionDateTime("INITIALIZED".equals(status) ? null : Instant.now()).build();
            entityManager.persist(admission);
            return admission;
        });
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }
}
