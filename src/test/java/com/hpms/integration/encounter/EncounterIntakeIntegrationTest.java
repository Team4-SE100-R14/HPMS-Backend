package com.hpms.integration.encounter;

import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.service.patient.PatientRegistrationService;
import com.hpms.service.security.token.JwtTokenService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The reception of a visit (UC-ADM-03) end to end over HTTP, against a real PostgreSQL and Redis: who may register,
 * where the patient is queued and with which number, that the queue lives in the database, and that two receptionists
 * at the same moment never get the same number or register the same patient twice.
 */
class EncounterIntakeIntegrationTest extends AbstractIntegrationTest {

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private ClinicalEncounterRepository encounterRepository;
    @Autowired private HealthRecordRepository healthRecordRepository;
    @Autowired private InpatientRecordRepository inpatientRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private PatientRegistrationService registrationService;
    @Autowired private StringRedisTemplate redis;

    private UserAccount receptionistAccount;
    private String receptionist;

    @BeforeEach
    void seed() {
        departmentRepository.save(Department.builder().departmentCode("DEP_EMERGENCY").departmentName("Khoa Cấp cứu")
                .departmentType("EMERGENCY").build());
        departmentRepository.save(Department.builder().departmentCode("DEP_OUTPATIENT")
                .departmentName("Khoa Khám ngoại trú").departmentType("OUTPATIENT").build());
        receptionistAccount = account("RECEPTIONIST");
        receptionist = token(receptionistAccount, List.of("DEP_OUTPATIENT"));
    }

    // ------------------------------------------------------------------
    // Routing and numbering
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A visit that is not an emergency joins the outpatient queue with priority 2 and the number 1")
    void nonEmergencyJoinsTheOutpatientQueue() throws Exception {
        String patientId = newPatient();

        String body = register(receptionist, patientId, "Ho kéo dài hai tuần", "NON_EMERGENCY")
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_OUTPATIENT"))
                .andExpect(jsonPath("$.data.priorityLevel").value(2))
                .andExpect(jsonPath("$.data.queueNumber").value(1))
                .andExpect(jsonPath("$.data.status").value("WAITING"))
                .andExpect(jsonPath("$.data.notifyFailed").value(false))
                .andReturn().getResponse().getContentAsString();

        String encounterId = JsonPath.read(body, "$.data.encounterId");
        assertThat(encounterId).matches("^PK-\\d{2}-\\d{4,}$");
        ClinicalEncounter saved = encounterRepository.findById(encounterId).orElseThrow();
        assertThat(saved.getDepartment().getDepartmentCode()).isEqualTo("DEP_OUTPATIENT");
        assertThat(saved.getAcuityCategory()).isEqualTo("NON_EMERGENCY");
        assertThat(saved.getPriorityLevel()).isEqualTo(2);
        assertThat(saved.getQueueNumber()).isEqualTo(1);
        assertThat(saved.getStatus()).isEqualTo("WAITING");
        assertThat(saved.getDoctor()).isNull();
        assertThat(saved.getChiefComplaint()).isEqualTo("Ho kéo dài hai tuần");
        assertThat(auditLogRepository.findAll()).filteredOn(entry -> encounterId.equals(entry.getTargetId()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getActionType()).isEqualTo("ADD");
                    assertThat(entry.getDataEntity()).isEqualTo("clinical_encounter");
                    assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
                    assertThat(entry.getChangeDiff()).doesNotContain("Ho kéo dài");
                });
    }

    @Test
    @DisplayName("An emergency joins the emergency queue with priority 1, counted apart from the outpatient queue")
    void emergencyHasItsOwnQueueAndNumbers() throws Exception {
        register(receptionist, newPatient(), "Ho kéo dài", "NON_EMERGENCY").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.queueNumber").value(1));
        register(receptionist, newPatient(), "Đau ngực, khó thở", "EMERGENCY").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_EMERGENCY"))
                .andExpect(jsonPath("$.data.priorityLevel").value(1))
                .andExpect(jsonPath("$.data.queueNumber").value(1));
        register(receptionist, newPatient(), "Sốt cao", "NON_EMERGENCY").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.queueNumber").value(2));
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A patient who already waits cannot be registered again, and nothing new is stored")
    void samePatientTwice() throws Exception {
        String patientId = newPatient();
        register(receptionist, patientId, "Ho kéo dài", "NON_EMERGENCY").andExpect(status().isCreated());

        register(receptionist, patientId, "Đau ngực", "EMERGENCY")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_001"));

        assertThat(encounterRepository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("A patient with an active inpatient admission is refused with ENC_014 until discharged")
    void activeInpatientIsRefusedUntilDischarged() throws Exception {
        Department ward = departmentRepository.save(Department.builder()
                .departmentCode("DEP_INPATIENT").departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").hasBeds(true).build());
        MedicalStaff doctor = staffRepository.save(MedicalStaff.builder()
                .staffId("NV-26-7777").fullName("BS. Nội trú").dateOfBirth(LocalDate.of(1985, 1, 1))
                .gender("MALE").phoneNumber("0909777777").address("1 Ward St").role("DOCTOR").build());

        for (String openStatus : List.of("INITIALIZED", "UNDER_TREATMENT")) {
            String patientId = newPatient();
            HealthRecord record = healthRecordRepository.findByPatient_PatientId(patientId).orElseThrow();
            Instant now = Instant.now();
            inpatientRepository.saveAndFlush(InpatientRecord.builder()
                    .inpatientId("BA-26-" + openStatus.length() + ThreadLocalRandom.current().nextInt(100, 999))
                    .healthRecord(record)
                    .admittingDepartment(ward)
                    .admissionDiagnosis("Viêm phổi")
                    .status(openStatus)
                    .admissionDateTime("UNDER_TREATMENT".equals(openStatus) ? now : null)
                    .attendingDoctor(doctor)
                    .build());

            register(receptionist, patientId, "Khám lại ngoài viện", "NON_EMERGENCY")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("ENC_014"));
        }

        String dischargedPatientId = newPatient();
        HealthRecord dischargedRecord = healthRecordRepository.findByPatient_PatientId(dischargedPatientId).orElseThrow();
        Instant dischargedAt = Instant.now();
        inpatientRepository.saveAndFlush(InpatientRecord.builder()
                .inpatientId("BA-26-9" + ThreadLocalRandom.current().nextInt(100, 999))
                .healthRecord(dischargedRecord)
                .admittingDepartment(ward)
                .admissionDiagnosis("Viêm phổi")
                .status("DISCHARGED")
                .admissionDateTime(dischargedAt.minusSeconds(3600))
                .dischargeDateTime(dischargedAt)
                .attendingDoctor(doctor)
                .build());

        register(receptionist, dischargedPatientId, "Tái khám sau xuất viện", "NON_EMERGENCY")
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("An unknown patient is 404, a short reason is 400, and nothing is stored")
    void unknownPatientAndBadInput() throws Exception {
        register(receptionist, "BN-26-9999", "Ho kéo dài", "NON_EMERGENCY")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_001"));
        register(receptionist, newPatient(), "ab", "NON_EMERGENCY")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));

        assertThat(encounterRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Only a receptionist registers a visit: a nurse, a doctor and an admin are refused and nothing is stored")
    void onlyTheFrontDeskRegisters() throws Exception {
        String patientId = newPatient();
        for (String role : List.of("NURSE", "DOCTOR", "ADMIN")) {
            register(token(account(role), List.of("DEP_EMERGENCY", "DEP_OUTPATIENT")), patientId, "Ho kéo dài",
                    "NON_EMERGENCY").andExpect(status().isForbidden());
        }
        mockMvc.perform(post("/api/v1/encounters").contentType(MediaType.APPLICATION_JSON)
                        .content(body(patientId, "Ho kéo dài", "NON_EMERGENCY")))
                .andExpect(status().isUnauthorized());

        assertThat(encounterRepository.findAll()).isEmpty();
    }

    // ------------------------------------------------------------------
    // Reading the queue
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A receptionist reads both queues, a nurse only her own, and she is refused the other one")
    void readingTheQueues() throws Exception {
        String outpatient = newPatient();
        String emergency = newPatient();
        register(receptionist, outpatient, "Ho kéo dài", "NON_EMERGENCY").andExpect(status().isCreated());
        register(receptionist, emergency, "Đau ngực", "EMERGENCY").andExpect(status().isCreated());

        // the emergency visit is called first
        queue(receptionist, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].patientId").value(emergency))
                .andExpect(jsonPath("$.data[1].patientId").value(outpatient))
                .andExpect(jsonPath("$.data[0].patientAge").isNumber())
                .andExpect(jsonPath("$.data[0].patientDateOfBirth").doesNotExist())
                .andExpect(jsonPath("$.data[0].citizenId").doesNotExist())
                .andExpect(jsonPath("$.data[0].phoneNumber").doesNotExist());

        String nurse = token(account("NURSE"), List.of("DEP_EMERGENCY"));
        queue(nurse, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].patientId").value(emergency));
        queue(nurse, "DEP_OUTPATIENT").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ENC_005"));
    }

    @Test
    @DisplayName("The queue is read from the database: it is whole after the real-time buffer in Redis is lost")
    void theQueueSurvivesTheLossOfTheCache() throws Exception {
        String first = newPatient();
        String second = newPatient();
        register(receptionist, first, "Ho kéo dài", "NON_EMERGENCY").andExpect(status().isCreated());
        register(receptionist, second, "Sốt cao", "NON_EMERGENCY").andExpect(status().isCreated());

        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });

        queue(receptionist, "DEP_OUTPATIENT").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].patientId").value(first))
                .andExpect(jsonPath("$.data[0].queueNumber").value(1))
                .andExpect(jsonPath("$.data[1].patientId").value(second))
                .andExpect(jsonPath("$.data[1].queueNumber").value(2));
    }

    // ------------------------------------------------------------------
    // Receptionists at the same moment
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Receptionists registering different patients at once each get a different number, 1 to N")
    void numbersAreUniqueUnderConcurrency() throws Exception {
        int visits = 12;
        List<String> patients = new ArrayList<>();
        for (int i = 0; i < visits; i++) {
            patients.add(newPatient());
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(visits);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (String patientId : patients) {
                results.add(pool.submit(() -> {
                    start.await();
                    String response = register(receptionist, patientId, "Ho kéo dài", "NON_EMERGENCY")
                            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
                    return JsonPath.<Integer>read(response, "$.data.queueNumber");
                }));
            }
            start.countDown();

            List<Integer> numbers = new ArrayList<>();
            for (Future<Integer> result : results) {
                numbers.add(result.get());
            }
            Collections.sort(numbers);
            assertThat(numbers).doesNotHaveDuplicates().first().isEqualTo(1);
            assertThat(numbers.get(numbers.size() - 1)).isEqualTo(visits);
            assertThat(encounterRepository.findAll()).hasSize(visits);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Two receptionists registering the same patient at once: one succeeds, the other is told the patient waits")
    void samePatientAtTheSameMoment() throws Exception {
        String patientId = newPatient();
        int attempts = 6;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return register(receptionist, patientId, "Ho kéo dài", "NON_EMERGENCY").andReturn().getResponse()
                            .getStatus();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(code -> code == 201).hasSize(1);
            assertThat(statuses).filteredOn(code -> code == 409).hasSize(attempts - 1);
            assertThat(encounterRepository.findAll()).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private ResultActions register(String token, String patientId, String reason, String acuity) throws Exception {
        return mockMvc.perform(post("/api/v1/encounters").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body(patientId, reason, acuity)));
    }

    private ResultActions queue(String token, String department) throws Exception {
        var request = get("/api/v1/encounters/queue").header("Authorization", "Bearer " + token);
        if (department != null) {
            request = request.param("department", department);
        }
        return mockMvc.perform(request);
    }

    private static String body(String patientId, String reason, String acuity) {
        return "{\"patientId\":\"" + patientId + "\",\"chiefComplaint\":\"" + reason + "\",\"acuityCategory\":\""
                + acuity + "\"}";
    }

    /** Registers a patient the way the front desk does, with a phone number no other test patient has. */
    private String newPatient() {
        String phone = "09" + String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000));
        String citizenId = "079" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
        return registrationService.register(new RegisterPatientRequest("Nguyễn Văn An", LocalDate.of(1990, 5, 17),
                "MALE", phone, "Lê Thị B", "0915000999", citizenId, null, null), receptionistAccount.getUserId())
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
