package com.hpms.integration.patient;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.patient.PatientRegisteredResponse;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.patient.PatientRegistrationService;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.token.JwtTokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Patient lookup (UC-ADM-01) and registration (UC-ADM-02) end to end over HTTP (H2, full Spring context), with
 * real tokens, real PII encryption and real audit rows. The citizen-ID and insurance UNIQUE constraints exist only
 * in the Flyway schema, so races on them are covered by the PostgreSQL run, not here.
 */
class PatientIntakeIntegrationTest extends AbstractIntegrationTest {

    private static final String CODE_PATTERN = "^BN-\\d{2}-\\d{4,}$";
    private static final String RECORD_PATTERN = "^HSSK-\\d{2}-\\d{4,}$";
    private static final LocalDate BORN = LocalDate.of(1990, 5, 17);

    // JUnit builds a new instance per test, so each test has its own identifiers
    private final String citizenId = "079" + digits(9);
    private final String phone = "090" + digits(7);
    private final String emergencyPhone = "091" + digits(7);
    private final String name = "Nguyễn Văn " + letters(6);
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private PiiProtector protector;
    @Autowired private PatientRepository patientRepository;
    @Autowired private HealthRecordRepository healthRecordRepository;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private PatientRegistrationService registrationService;

    // ------------------------------------------------------------------
    // Registration
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A receptionist registers a patient: code, health record, protected PII and audit are all created")
    void registersPatientWithHealthRecord() throws Exception {
        String token = token("RECEPTIONIST");

        String response = register(token, registration(citizenId, phone))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.patient.patientId").value(org.hamcrest.Matchers.matchesPattern(CODE_PATTERN)))
                .andExpect(jsonPath("$.data.patient.healthRecordId")
                        .value(org.hamcrest.Matchers.matchesPattern(RECORD_PATTERN)))
                .andExpect(jsonPath("$.data.patient.citizenIdMasked").value(masked(citizenId)))
                .andExpect(jsonPath("$.data.patient.phoneNumberMasked").value(masked(phone)))
                .andExpect(jsonPath("$.data.phoneSharedWithOtherPatient").value(false))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain(citizenId, phone, emergencyPhone);

        String patientId = com.jayway.jsonpath.JsonPath.read(response, "$.data.patient.patientId");
        String recordId = com.jayway.jsonpath.JsonPath.read(response, "$.data.patient.healthRecordId");

        Patient saved = patientRepository.findById(patientId).orElseThrow();
        assertThat(saved.getCitizenId()).isNotEqualTo(citizenId);
        assertThat(protector.reveal(saved.getCitizenId())).isEqualTo(citizenId);
        assertThat(protector.reveal(saved.getPhoneNumber())).isEqualTo(phone);
        assertThat(protector.reveal(saved.getEmergencyContactPhone())).isEqualTo(emergencyPhone);
        assertThat(saved.getCitizenIdHash()).isEqualTo(protector.searchHash(PiiField.CITIZEN_ID, citizenId));
        assertThat(saved.getPhoneNumberHash()).isEqualTo(protector.searchHash(PiiField.PHONE_NUMBER, phone));
        assertThat(protector.maskedView(PiiField.EMERGENCY_CONTACT_PHONE, saved.getEmergencyContactPhone()))
                .isEqualTo(masked(emergencyPhone));
        assertThat(saved.getFullName()).isEqualTo(name);
        assertThat(healthRecordRepository.findById(recordId).orElseThrow().getPatient().getPatientId())
                .isEqualTo(patientId);

        assertThat(auditLogRepository.findAll()).filteredOn(entry -> patientId.equals(entry.getTargetId()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getActionType()).isEqualTo("ADD");
                    assertThat(entry.getDataEntity()).isEqualTo("patient");
                    assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
                    assertThat(entry.getChangeDiff()).contains(recordId).doesNotContain(citizenId, phone, name);
                });
    }

    @Test
    @DisplayName("Optional details (health insurance and address) may be left out while CCCD is persisted")
    void optionalDetailsMayBeOmitted() throws Exception {
        String body = json(name, BORN.toString(), "FEMALE", phone, "Trần Thị B", emergencyPhone, citizenId, null, null);

        register(token("RECEPTIONIST"), body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.patient.citizenIdMasked").value(masked(citizenId)));

        Patient saved = patientRepository.findAll().stream()
                .filter(p -> name.equals(p.getFullName())).findFirst().orElseThrow();
        assertThat(saved.getAddress()).isNull();
        assertThat(saved.getCitizenIdHash()).isEqualTo(protector.searchHash(PiiField.CITIZEN_ID, citizenId));
        assertThat(saved.getHealthInsuranceNumberHash()).isNull();
    }

    @Test
    @DisplayName("A citizen ID that already belongs to a patient is refused and nothing is created")
    void duplicateCitizenIdIsRefused() throws Exception {
        String token = token("RECEPTIONIST");
        register(token, registration(citizenId, phone)).andExpect(status().isCreated());
        long patients = patientRepository.count();
        long records = healthRecordRepository.count();

        register(token, registration(citizenId, "093" + digits(7)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("PAT_002"));

        assertThat(patientRepository.count()).isEqualTo(patients);
        assertThat(healthRecordRepository.count()).isEqualTo(records);
    }

    @Test
    @DisplayName("A phone number shared with another patient is allowed and flagged")
    void sharedPhoneIsFlagged() throws Exception {
        String token = token("RECEPTIONIST");
        register(token, registration(citizenId, phone)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.phoneSharedWithOtherPatient").value(false));

        register(token, registration("079" + digits(9), phone)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.phoneSharedWithOtherPatient").value(true));
    }

    @Test
    @DisplayName("A health insurance number that already belongs to a patient is refused")
    void duplicateInsuranceIsRefused() throws Exception {
        String token = token("RECEPTIONIST");
        String insurance = "DN" + digits(12);
        register(token, json(name, BORN.toString(), "MALE", phone, "Lê C", emergencyPhone, citizenId, insurance, "1 A St"))
                .andExpect(status().isCreated());

        register(token, json(name, BORN.toString(), "MALE", "093" + digits(7), "Lê C", emergencyPhone, "079" + digits(9),
                insurance.toLowerCase(), null))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("PAT_009"));
    }

    @Test
    @DisplayName("Missing or malformed details are rejected before anything is saved")
    void validatesInput() throws Exception {
        String token = token("RECEPTIONIST");
        long patients = patientRepository.count();

        // no emergency contact
        register(token, json(name, BORN.toString(), "MALE", phone, null, null, citizenId, null, null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_002"));
        // missing CCCD
        register(token, json(name, BORN.toString(), "MALE", phone, "Lê C", emergencyPhone, null, null, null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_002"));
        // CCCD with 11 digits
        register(token, registration("07909500012", phone)).andExpect(status().isBadRequest());
        // born in the future
        register(token, json(name, LocalDate.now().plusDays(1).toString(), "MALE", phone, "Lê C", emergencyPhone,
                citizenId, null, null)).andExpect(status().isBadRequest());
        // unknown gender, bad phone
        register(token, json(name, BORN.toString(), "ROBOT", phone, "Lê C", emergencyPhone, citizenId, null, null))
                .andExpect(status().isBadRequest());
        register(token, json(name, BORN.toString(), "MALE", "12345", "Lê C", emergencyPhone, citizenId, null, null))
                .andExpect(status().isBadRequest());
        register(token, "{}").andExpect(status().isBadRequest());

        assertThat(patientRepository.count()).isEqualTo(patients);
    }

    @Test
    @DisplayName("Registrations made at the same moment get different, valid codes")
    void parallelRegistrationsGetDistinctCodes() throws Exception {
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<PatientRegisteredResponse>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            RegisterPatientRequest request = new RegisterPatientRequest(name, BORN, "MALE", "090" + digits(7),
                    "Lê C", emergencyPhone, "079" + digits(9), null, null);
            results.add(pool.submit(() -> {
                start.await();
                return registrationService.register(request, null);
            }));
        }
        start.countDown();
        List<String> codes = new ArrayList<>();
        List<String> records = new ArrayList<>();
        for (Future<PatientRegisteredResponse> result : results) {
            PatientRegisteredResponse registered = result.get();
            codes.add(registered.patient().patientId());
            records.add(registered.patient().healthRecordId());
        }
        pool.shutdown();

        assertThat(codes).doesNotHaveDuplicates().allMatch(code -> code.matches(CODE_PATTERN));
        assertThat(records).doesNotHaveDuplicates().allMatch(code -> code.matches(RECORD_PATTERN));
    }

    @Test
    @DisplayName("Racing registrations with one citizen ID: one wins, the rest get the duplicate error")
    void raceOnSameCitizenIdHasOneWinner() throws Exception {
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            RegisterPatientRequest request = new RegisterPatientRequest(name, BORN, "MALE", "090" + digits(7),
                    "Lê C", emergencyPhone, citizenId, null, null);
            results.add(pool.submit(() -> {
                start.await();
                try {
                    registrationService.register(request, null);
                    return "OK";
                } catch (com.hpms.exception.AppException e) {
                    return e.getCode();
                }
            }));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> result : results) {
            outcomes.add(result.get());
        }
        pool.shutdown();

        assertThat(outcomes).containsOnly("OK", "PAT_002").filteredOn("OK"::equals).hasSize(1);
        assertThat(patientRepository.findAll().stream()
                .filter(p -> protector.searchHash(PiiField.CITIZEN_ID, citizenId).equals(p.getCitizenIdHash())))
                .hasSize(1);
    }

    // ------------------------------------------------------------------
    // Lookup
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A patient is found by CCCD, by phone number, and by name with date of birth, always masked")
    void findsPatientEachWay() throws Exception {
        String token = token("RECEPTIONIST");
        String response = register(token, registration(citizenId, phone)).andReturn().getResponse().getContentAsString();
        String patientId = com.jayway.jsonpath.JsonPath.read(response, "$.data.patient.patientId");
        String recordId = com.jayway.jsonpath.JsonPath.read(response, "$.data.patient.healthRecordId");

        for (String criteria : new String[] {
                "{\"citizenId\":\"" + citizenId + "\"}",
                "{\"phoneNumber\":\"" + phone + "\"}",
                "{\"fullName\":\"" + name.toUpperCase() + "\"}",
                "{\"fullName\":\"" + name.toUpperCase() + "\",\"dateOfBirth\":\"" + BORN + "\"}"}) {
            String found = search(token, criteria)
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].patientId").value(patientId))
                    .andExpect(jsonPath("$.data[0].healthRecordId").value(recordId))
                    .andExpect(jsonPath("$.data[0].citizenIdMasked").value(masked(citizenId)))
                    .andExpect(jsonPath("$.data[0].phoneNumberMasked").value(masked(phone)))
                    .andReturn().getResponse().getContentAsString();
            assertThat(found).doesNotContain(citizenId, phone, emergencyPhone);
        }
    }

    @Test
    @DisplayName("A name typed without tone marks, in any case, finds the accented name")
    void nameSearchIgnoresToneMarks() throws Exception {
        String token = token("RECEPTIONIST");
        register(token, registration(citizenId, phone)).andExpect(status().isCreated());
        String suffix = name.substring("Nguyễn Văn ".length());

        for (String typed : new String[] {"nguyen van " + suffix, "NGUYỄN VĂN " + suffix.toUpperCase(),
                "Nguyên văn " + suffix, "van " + suffix, "  nguyen   van  " + suffix + " "}) {
            search(token, "{\"fullName\":\"" + typed + "\",\"dateOfBirth\":\"" + BORN + "\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].fullName").value(name));
        }
        // a different name still does not match
        search(token, "{\"fullName\":\"tran\",\"dateOfBirth\":\"" + BORN.plusDays(1) + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Nobody matching gives an empty list, not an error")
    void noMatchIsEmpty() throws Exception {
        search(token("RECEPTIONIST"), "{\"citizenId\":\"" + citizenId + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0))
                .andExpect(jsonPath("$.message").value("Không tìm thấy bệnh nhân trùng khớp"));
    }

    @Test
    @DisplayName("Wildcards typed into the name are literal characters")
    void nameWildcardsAreLiteral() throws Exception {
        String token = token("RECEPTIONIST");
        register(token, registration(citizenId, phone)).andExpect(status().isCreated());

        search(token, "{\"fullName\":\"%\",\"dateOfBirth\":\"" + BORN + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        search(token, "{\"fullName\":\"_\",\"dateOfBirth\":\"" + BORN + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Exactly one way of searching is required")
    void requiresExactlyOneCriterion() throws Exception {
        String token = token("RECEPTIONIST");

        for (String criteria : new String[] {
                "{}",
                "{\"citizenId\":\"" + citizenId + "\",\"phoneNumber\":\"" + phone + "\"}",
                "{\"fullName\":\"A\"}",
                "{\"dateOfBirth\":\"" + BORN + "\"}",
                "{\"citizenId\":\"" + citizenId + "\",\"fullName\":\"" + name + "\",\"dateOfBirth\":\"" + BORN + "\"}"}) {
            search(token, criteria).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("PAT_010"));
        }
        search(token, "{\"citizenId\":\"123\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));
    }

    @Test
    @DisplayName("Lookups are audited by criterion without the value; a bad request is a recorded refusal")
    void lookupsAreAudited() throws Exception {
        UserAccount actor = account("RECEPTIONIST");
        String token = tokenFor(actor);
        register(token, registration(citizenId, phone)).andExpect(status().isCreated());

        search(token, "{\"citizenId\":\"" + citizenId + "\"}").andExpect(status().isOk());
        search(token, "{}").andExpect(status().isBadRequest());

        List<SystemAuditLog> entries = auditLogRepository.findAll().stream()
                .filter(entry -> "patient.search".equals(entry.getDataEntity())
                        && entry.getActor() != null && actor.getUserId().equals(entry.getActor().getUserId()))
                .toList();
        assertThat(entries).hasSize(2);
        assertThat(entries).filteredOn(entry -> "SUCCESS".equals(entry.getOutcome())).singleElement()
                .satisfies(entry -> {
                    assertThat(entry.getActionType()).isEqualTo("VIEW");
                    // PostgreSQL stores jsonb with its own spacing
                    assertThat(entry.getChangeDiff().replace(" ", "")).contains("CITIZEN_ID")
                            .contains("\"resultCount\":\"1\"").doesNotContain(citizenId);
                });
        assertThat(entries).filteredOn(entry -> "FAILURE".equals(entry.getOutcome())).hasSize(1);
    }

    // ------------------------------------------------------------------
    // Who may call
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Only receptionists may search or register")
    void otherRolesAreForbidden() throws Exception {
        for (String role : new String[] {"ADMIN", "DOCTOR", "NURSE", "PARACLINICAL_TECHNICIAN", "PATIENT"}) {
            String token = token(role);
            search(token, "{\"citizenId\":\"" + citizenId + "\"}")
                    .andExpect(status().isForbidden());
            register(token, registration(citizenId, phone)).andExpect(status().isForbidden());
        }
        assertThat(patientRepository.findAll()).noneMatch(p -> name.equals(p.getFullName()));
    }

    @Test
    @DisplayName("Without a token the routes are closed")
    void anonymousIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/patients/search").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"citizenId\":\"" + citizenId + "\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/patients").contentType(MediaType.APPLICATION_JSON)
                        .content(registration(citizenId, phone)))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ResultActions register(String token, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/patients").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions search(String token, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/patients/search").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String registration(String citizen, String phoneNumber) {
        return json(name, BORN.toString(), "MALE", phoneNumber, "Lê Thị C", emergencyPhone, citizen, null,
                "24 Riverside Avenue");
    }

    private static String json(String fullName, String dateOfBirth, String gender, String phoneNumber,
                               String emergencyName, String emergencyPhoneNumber, String citizen,
                               String insurance, String address) {
        StringBuilder body = new StringBuilder("{");
        append(body, "fullName", fullName);
        append(body, "dateOfBirth", dateOfBirth);
        append(body, "gender", gender);
        append(body, "phoneNumber", phoneNumber);
        append(body, "emergencyContactName", emergencyName);
        append(body, "emergencyContactPhone", emergencyPhoneNumber);
        append(body, "citizenId", citizen);
        append(body, "healthInsuranceNumber", insurance);
        append(body, "address", address);
        if (body.charAt(body.length() - 1) == ',') {
            body.setLength(body.length() - 1);
        }
        return body.append('}').toString();
    }

    private static void append(StringBuilder body, String key, String value) {
        if (value != null) {
            body.append('"').append(key).append("\":\"").append(value).append("\",");
        }
    }

    private UserAccount account(String role) {
        return userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
    }

    private String tokenFor(UserAccount user) {
        return jwtTokenService.issueAccessToken(user.getUserId(), user.getRole(), "ses_" + UUID.randomUUID(), List.of());
    }

    private String token(String role) {
        return tokenFor(account(role));
    }

    /** Lower-case letters only (a name has no digits), different on every call. */
    private static String letters(int length) {
        StringBuilder letters = new StringBuilder();
        for (int i = 0; i < length; i++) {
            letters.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
        }
        return letters.toString();
    }

    private static String masked(String value) {
        return value.substring(0, 3) + "x".repeat(value.length() - 6) + value.substring(value.length() - 3);
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < length; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }
}
