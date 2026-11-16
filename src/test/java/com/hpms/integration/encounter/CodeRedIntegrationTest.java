package com.hpms.integration.encounter;

import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.patient.PatientRegistrationService;
import com.hpms.service.security.token.JwtTokenService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A Code Red visit end to end over HTTP, against a real PostgreSQL and Redis: the temporary patient and the visit that
 * are created, the place at the head of the emergency queue, the list of cases still waiting for an identity, and
 * entering that identity.
 */
class CodeRedIntegrationTest extends AbstractIntegrationTest {

    private static final String CONDITION = "Ngưng tim, ngưng thở tối khẩn";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private ClinicalEncounterRepository encounterRepository;
    @Autowired private PatientRepository patientRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private PatientRegistrationService registrationService;

    private UserAccount receptionistAccount;
    private String receptionist;

    @BeforeEach
    void seed() {
        departmentRepository.save(Department.builder().departmentCode("DEP_EMERGENCY").departmentName("Khoa Cấp cứu")
                .departmentType("EMERGENCY").build());
        departmentRepository.save(Department.builder().departmentCode("DEP_OUTPATIENT")
                .departmentName("Khoa Khám ngoại trú").departmentType("OUTPATIENT").build());
        receptionistAccount = account("RECEPTIONIST");
        receptionist = token(receptionistAccount, List.of());
    }

    @Test
    @DisplayName("A Code Red visit creates a temporary patient and an emergency visit, and is audited without the condition")
    void startsACodeRedVisit() throws Exception {
        String response = codeRed(receptionist, CONDITION)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_EMERGENCY"))
                .andExpect(jsonPath("$.data.priorityLevel").value(1))
                .andExpect(jsonPath("$.data.queueNumber").value(1))
                .andExpect(jsonPath("$.data.status").value("WAITING"))
                .andExpect(jsonPath("$.data.notifyFailed").value(false))
                .andReturn().getResponse().getContentAsString();

        String encounterId = JsonPath.read(response, "$.data.encounterId");
        String patientId = JsonPath.read(response, "$.data.patientId");
        assertThat((String) JsonPath.read(response, "$.data.temporaryName")).startsWith("CODE RED - ");

        ClinicalEncounter encounter = encounterRepository.findById(encounterId).orElseThrow();
        assertThat(encounter.getIsCodeRed()).isTrue();
        assertThat(encounter.getAcuityCategory()).isEqualTo("EMERGENCY");
        assertThat(encounter.getChiefComplaint()).isEqualTo(CONDITION);
        assertThat(encounter.getDoctor()).isNull();
        Patient patient = patientRepository.findById(patientId).orElseThrow();
        assertThat(patient.getIsTemporary()).isTrue();
        assertThat(patient.getCitizenId()).isNull();
        assertThat(patient.getPhoneNumberHash()).isNull();

        assertThat(auditLogRepository.findAll()).filteredOn(entry -> encounterId.equals(entry.getTargetId()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getActionType()).isEqualTo("ADD");
                    assertThat(entry.getChangeDiff()).contains("codeRed").doesNotContain("Ngưng tim");
                });
    }

    @Test
    @DisplayName("The Code Red visit is the first line of the emergency queue, ahead of an emergency that came earlier")
    void headsTheEmergencyQueue() throws Exception {
        String earlier = newPatient();
        mockMvc.perform(post("/api/v1/encounters").header("Authorization", "Bearer " + receptionist)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientId\":\"" + earlier + "\",\"chiefComplaint\":\"Đau ngực\","
                                + "\"acuityCategory\":\"EMERGENCY\"}"))
                .andExpect(status().isCreated());
        codeRed(receptionist, CONDITION).andExpect(status().isCreated());

        String nurse = token(account("NURSE"), List.of("DEP_EMERGENCY"));
        mockMvc.perform(get("/api/v1/encounters/queue").header("Authorization", "Bearer " + nurse))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].codeRed").value(true))
                .andExpect(jsonPath("$.data[0].queueNumber").value(2))
                .andExpect(jsonPath("$.data[0].patientAge").doesNotExist())
                .andExpect(jsonPath("$.data[0].patientGender").doesNotExist())
                .andExpect(jsonPath("$.data[1].patientId").value(earlier))
                .andExpect(jsonPath("$.data[1].codeRed").value(false))
                .andExpect(jsonPath("$.data[1].patientAge").isNumber());
    }

    @Test
    @DisplayName("A nurse of the emergency department may start one; a nurse of another department and a doctor may not")
    void whoMayStart() throws Exception {
        codeRed(token(account("NURSE"), List.of("DEP_EMERGENCY")), CONDITION).andExpect(status().isCreated());

        codeRed(token(account("NURSE"), List.of("DEP_OUTPATIENT")), CONDITION).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ENC_009"));
        codeRed(token(account("DOCTOR"), List.of("DEP_EMERGENCY")), CONDITION).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/encounters/code-red").contentType(MediaType.APPLICATION_JSON)
                        .content(body(CONDITION)))
                .andExpect(status().isUnauthorized());

        assertThat(encounterRepository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("A missing condition is 400 and nothing is created")
    void theConditionIsRequired() throws Exception {
        codeRed(receptionist, "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));

        assertThat(encounterRepository.findAll()).isEmpty();
        assertThat(patientRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("The sixth Code Red visit of one user within ten minutes is refused with ENC_006")
    void tooManyInAShortTime() throws Exception {
        for (int i = 0; i < 5; i++) {
            codeRed(receptionist, CONDITION).andExpect(status().isCreated());
        }

        codeRed(receptionist, CONDITION).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("ENC_006"));

        assertThat(encounterRepository.findAll()).hasSize(5);
    }

    @Test
    @DisplayName("The list shows the visits without an identity; entering the identity removes the visit from it and keeps its place")
    void completingTheIdentity() throws Exception {
        String response = codeRed(receptionist, CONDITION).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String encounterId = JsonPath.read(response, "$.data.encounterId");
        String patientId = JsonPath.read(response, "$.data.patientId");

        mockMvc.perform(get("/api/v1/encounters/code-red/unidentified").header("Authorization", "Bearer " + receptionist))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].encounterId").value(encounterId))
                .andExpect(jsonPath("$.data[0].patientCondition").value(CONDITION))
                .andExpect(jsonPath("$.data[0].citizenId").doesNotExist());

        String citizenId = String.format("%012d", ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
        identity(receptionist, encounterId, citizenId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.patientId").value(patientId))
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.data.citizenIdMasked").value(org.hamcrest.Matchers.not(citizenId)));

        Patient patient = patientRepository.findById(patientId).orElseThrow();
        assertThat(patient.getIsTemporary()).isFalse();
        assertThat(patient.getFullName()).isEqualTo("Nguyễn Văn An");
        assertThat(patient.getDateOfBirth()).isEqualTo(LocalDate.of(1985, 8, 15));
        assertThat(patient.getCitizenIdHash()).isNotNull();
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getIsCodeRed()).isTrue();

        mockMvc.perform(get("/api/v1/encounters/code-red/unidentified").header("Authorization", "Bearer " + receptionist))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        // the visit is still first in the queue, now under the real name and with a real age
        mockMvc.perform(get("/api/v1/encounters/queue").header("Authorization", "Bearer " + receptionist))
                .andExpect(jsonPath("$.data[0].patientName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.data[0].patientAge").isNumber())
                .andExpect(jsonPath("$.data[0].codeRed").value(true));

        identity(receptionist, encounterId, citizenId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_007"));
    }

    @Test
    @DisplayName("A citizen ID that belongs to another patient is refused with PAT_002 and the patient stays temporary")
    void duplicateCitizenId() throws Exception {
        String citizenId = String.format("%012d", ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
        registrationService.register(new RegisterPatientRequest("Trần Văn Bình", LocalDate.of(1970, 1, 1), "MALE",
                phone(), "Lê Thị B", "0915000999", citizenId, null, null), receptionistAccount.getUserId());
        String response = codeRed(receptionist, CONDITION).andReturn().getResponse().getContentAsString();
        String encounterId = JsonPath.read(response, "$.data.encounterId");
        String patientId = JsonPath.read(response, "$.data.patientId");

        identity(receptionist, encounterId, citizenId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("PAT_002"));

        assertThat(patientRepository.findById(patientId).orElseThrow().getIsTemporary()).isTrue();
    }

    @Test
    @DisplayName("Only a receptionist enters an identity, and an ordinary visit is not found as a Code Red visit")
    void identityPermissionsAndUnknownVisit() throws Exception {
        String response = codeRed(receptionist, CONDITION).andReturn().getResponse().getContentAsString();
        String encounterId = JsonPath.read(response, "$.data.encounterId");

        identity(token(account("NURSE"), List.of("DEP_EMERGENCY")), encounterId, null).andExpect(status().isForbidden());
        identity(receptionist, "PK-26-9999", null).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ENC_008"));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private ResultActions codeRed(String token, String condition) throws Exception {
        return mockMvc.perform(post("/api/v1/encounters/code-red").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body(condition)));
    }

    private ResultActions identity(String token, String encounterId, String citizenId) throws Exception {
        String citizen = citizenId == null ? "" : ",\"citizenId\":\"" + citizenId + "\"";
        return mockMvc.perform(put("/api/v1/encounters/code-red/" + encounterId + "/identity")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Nguyễn Văn An\",\"dateOfBirth\":\"1985-08-15\",\"gender\":\"MALE\","
                        + "\"phoneNumber\":\"" + phone() + "\",\"emergencyContactName\":\"Nguyễn Thị Bình\","
                        + "\"emergencyContactPhone\":\"0912345678\"" + citizen + "}"));
    }

    private static String body(String condition) {
        return "{\"patientCondition\":\"" + condition + "\"}";
    }

    private static String phone() {
        return "09" + String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000));
    }

    private String newPatient() {
        return registrationService.register(new RegisterPatientRequest("Nguyễn Văn An", LocalDate.of(1990, 5, 17),
                "MALE", phone(), "Lê Thị B", "0915000999", null, null, null), receptionistAccount.getUserId())
                .patient().patientId();
    }

    private UserAccount account(String role) {
        return userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
    }

    private String token(UserAccount user, List<String> departments) {
        return jwtTokenService.issueAccessToken(user.getUserId(), user.getRole(), "ses_" + UUID.randomUUID(),
                departments);
    }
}
