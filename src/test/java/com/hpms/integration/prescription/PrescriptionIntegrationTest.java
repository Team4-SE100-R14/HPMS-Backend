package com.hpms.integration.prescription;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.DrugInteraction;
import com.hpms.entity.prescription.Medication;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.prescription.DrugInteractionRepository;
import com.hpms.repository.prescription.MedicationRepository;
import com.hpms.service.security.token.JwtTokenService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end electronic prescription workflow against real PostgreSQL, Flyway triggers and Spring Security:
 * create draft -> safety check -> draft edit invalidates stale check -> re-check -> lock -> immutability -> replace.
 */
class PrescriptionIntegrationTest extends AbstractIntegrationTest {

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private MedicationRepository medicationRepository;
    @Autowired private DrugInteractionRepository interactionRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("Should enforce safety check freshness, mild allergy warnings, lock immutability and replacement")
    void fullPrescriptionLifecycleAndDatabaseIntegrity() throws Exception {
        Doctor doctor = doctor();
        String patientId = newPatient();
        String encounterId = newEncounter(patientId, doctor);

        medication("TH-PARA", "Paracetamol 500mg", "Paracetamol");
        medication("TH-WARF", "Warfarin 5mg", "Warfarin");
        medication("TH-ASPI", "Aspirin 81mg", "Aspirin");
        interactionRepository.save(DrugInteraction.builder()
                .interactionId("TT-SEED-001")
                .ingredientA("Warfarin")
                .ingredientB("Aspirin")
                .severity("SEVERE")
                .description("High bleeding risk")
                .build());

        // 1. Create draft with Paracetamol
        MvcResult createResult = mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/prescriptions")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "doctorInstructions": "Uống sau ăn",
                                  "lines": [{
                                    "medicationId": "TH-PARA",
                                    "quantity": 10,
                                    "dosageInstructions": "1 viên/lần",
                                    "administrationRoute": "Đường uống",
                                    "usageFrequency": "Sáng tối",
                                    "durationDays": 5
                                  }]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn();

        JsonNode createdData = objectMapper.readTree(createResult.getResponse().getContentAsString()).path("data");
        String prescriptionId = createdData.path("prescriptionId").asString();
        String detailId = createdData.path("lines").get(0).path("detailId").asString();

        // 2. Locking before any safety check is refused (RX_012)
        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/lock")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RX_012"));

        // 3. Safety check on Paracetamol -> ALLOW
        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/safety-check")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("ALLOW"))
                .andExpect(jsonPath("$.data.canProceed").value(true));

        // 4. Edit draft after safety check to add Warfarin + Aspirin (SEVERE DDI)
        mockMvc.perform(put("/api/v1/prescriptions/" + prescriptionId)
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "doctorInstructions": "Uống sau ăn",
                                  "lines": [
                                    {
                                      "detailId": "%s",
                                      "medicationId": "TH-PARA",
                                      "quantity": 10,
                                      "dosageInstructions": "1 viên/lần",
                                      "administrationRoute": "Đường uống",
                                      "usageFrequency": "Sáng tối",
                                      "durationDays": 5
                                    },
                                    {
                                      "medicationId": "TH-WARF",
                                      "quantity": 30,
                                      "dosageInstructions": "1 viên/lần",
                                      "administrationRoute": "Đường uống",
                                      "usageFrequency": "Tối",
                                      "durationDays": 30
                                    },
                                    {
                                      "medicationId": "TH-ASPI",
                                      "quantity": 30,
                                      "dosageInstructions": "1 viên/lần",
                                      "administrationRoute": "Đường uống",
                                      "usageFrequency": "Sáng",
                                      "durationDays": 30
                                    }
                                  ]
                                }
                                """.formatted(detailId)))
                .andExpect(status().isOk());

        // 5. Stale ALLOW check must NOT allow locking the modified draft (RX_012)
        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/lock")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RX_012"));

        // 5b. Reading the check back says the same: it is stale and cannot be used to proceed
        mockMvc.perform(get("/api/v1/prescriptions/" + prescriptionId + "/safety-check")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("ALLOW"))
                .andExpect(jsonPath("$.data.stale").value(true))
                .andExpect(jsonPath("$.data.canProceed").value(false));

        // 6. Re-evaluate safety -> BLOCK due to Warfarin + Aspirin
        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/safety-check")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("BLOCK"))
                .andExpect(jsonPath("$.data.canProceed").value(false))
                // The cached Warfarin + Aspirin conflict wins over pairs RxCheck could not verify in this test.
                .andExpect(jsonPath("$.data.ddiCheckResult").value("CONFLICT"));

        // 7. Edit back to Paracetamol only, add MILD allergy -> WARNING requiring justification
        jdbc.update("INSERT INTO drug_allergy_history (allergy_id, patient_id, active_ingredient, severity, "
                        + "clinical_manifestation, is_active) VALUES (?, ?, 'Paracetamol', 'MILD', 'Ngứa nhẹ', TRUE)",
                "ALG-" + UUID.randomUUID().toString().substring(0, 8), patientId);

        mockMvc.perform(put("/api/v1/prescriptions/" + prescriptionId)
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "doctorInstructions": "Uống sau ăn",
                                  "lines": [{
                                    "detailId": "%s",
                                    "medicationId": "TH-PARA",
                                    "quantity": 10,
                                    "dosageInstructions": "1 viên/lần",
                                    "administrationRoute": "Đường uống",
                                    "usageFrequency": "Sáng tối",
                                    "durationDays": 5
                                  }]
                                }
                                """.formatted(detailId)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/safety-check")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("WARNING"))
                .andExpect(jsonPath("$.data.canProceed").value(false));

        mockMvc.perform(get("/api/v1/prescriptions/" + prescriptionId + "/safety-check")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("WARNING"))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.warnings.length()").value(1))
                .andExpect(jsonPath("$.data.allergyConflicts.length()").value(1))
                .andExpect(jsonPath("$.data.allergyConflicts[0].activeIngredient").value("Paracetamol"));

        // Lock without justification refused (RX_013)
        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/lock")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("RX_013"));

        // Lock with justification succeeds
        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/lock")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clinicalJustification\":\"Theo dõi phản ứng da, cần hạ sốt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOCKED"));

        // 8. Database triggers enforce immutability on locked prescription and append-only safety check
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE prescription SET doctor_instructions = 'Tampered' WHERE prescription_id = ?", prescriptionId))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE medication_safety_check SET system_decision = 'ALLOW' WHERE prescription_id = ?", prescriptionId))
                .isInstanceOf(DataAccessException.class);

        // 9. Replace locked prescription creates a new DRAFT referencing parent
        MvcResult replaceResult = mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/replace")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replacementReason\":\"Chuyển thuốc khác phù hợp hơn\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.replacesPrescriptionId").value(prescriptionId))
                .andReturn();

        String replacementId = objectMapper.readTree(replaceResult.getResponse().getContentAsString())
                .path("data").path("prescriptionId").asString();
        assertThat(replacementId).isNotEqualTo(prescriptionId);

        // Workspace shows both draft replacement and standing effective prescription
        mockMvc.perform(get("/api/v1/encounters/" + encounterId + "/prescription")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draft.prescriptionId").value(replacementId))
                .andExpect(jsonPath("$.data.effective.prescriptionId").value(prescriptionId));
    }

    @Test
    @DisplayName("An allergy recorded during the visit blocks the draft, and stopping it lets the draft through again")
    void allergyRecordedDuringTheVisitBlocksTheDraft() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor);
        medication("TH-PARA", "Paracetamol 500mg", "Paracetamol");
        String prescriptionId = createParacetamolDraft(encounterId, doctor);
        String safetyCheckUrl = "/api/v1/prescriptions/" + prescriptionId + "/safety-check";
        mockMvc.perform(post(safetyCheckUrl).header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("ALLOW"));

        ResultActions recorded = mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/health-record/allergies")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activeIngredient\": \"paracetamol\", \"severity\": \"SEVERE\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.activeIngredient").value("Paracetamol"))
                .andExpect(jsonPath("$.data.matchesFormulary").value(true));

        mockMvc.perform(get(safetyCheckUrl).header("Authorization", "Bearer " + doctor.token()))
                .andExpect(jsonPath("$.data.stale").value(true));
        mockMvc.perform(post("/api/v1/prescriptions/" + prescriptionId + "/lock")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RX_012"));
        mockMvc.perform(post(safetyCheckUrl).header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("BLOCK"));

        String allergyId = dataOf(recorded).path("allergyId").asString();
        mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/health-record/allergies/" + allergyId
                        + "/deactivate")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Nhập nhầm hoạt chất\"}"))
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM drug_allergy_history WHERE allergy_id = ? AND NOT is_active "
                + "AND deactivated_at IS NOT NULL AND deactivation_reason IS NOT NULL", allergyId)).isEqualTo(1);
        mockMvc.perform(get("/api/v1/encounters/" + encounterId + "/health-record")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(jsonPath("$.data.allergies.length()").value(0));
        mockMvc.perform(post(safetyCheckUrl).header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("ALLOW"));
    }

    @Test
    @DisplayName("A condition recorded during the visit is read back once, and its status can be changed")
    void conditionRecordedAndChangedDuringTheVisit() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor);
        jdbc.update("INSERT INTO icd10_diagnosis (icd10_code, disease_name_vi, is_chronic_disease) "
                + "VALUES ('E11', 'Đái tháo đường type 2', TRUE)");
        String body = "{\"icd10Code\": \"E11\", \"diagnosisDate\": \"2024-05-02\", \"status\": \"ONGOING\"}";
        String healthRecordUrl = "/api/v1/encounters/" + encounterId + "/health-record";

        ResultActions recorded = mockMvc.perform(post(healthRecordUrl + "/medical-histories")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.chronicDisease").value(true));
        String historyId = dataOf(recorded).path("historyId").asString();
        mockMvc.perform(post(healthRecordUrl + "/medical-histories")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_011"));

        mockMvc.perform(get(healthRecordUrl).header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.medicalHistory.length()").value(1))
                .andExpect(jsonPath("$.data.medicalHistory[0].icd10Code").value("E11"))
                .andExpect(jsonPath("$.data.medicalHistory[0].diagnosisDate").value("2024-05-02"))
                .andExpect(jsonPath("$.data.medicalHistory[0].chronicDisease").value(true));

        mockMvc.perform(patch(healthRecordUrl + "/medical-histories/" + historyId)
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"TREATED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get(healthRecordUrl).header("Authorization", "Bearer " + doctor.token()))
                .andExpect(jsonPath("$.data.medicalHistory[0].status").value("TREATED"));
    }

    @Test
    @DisplayName("Database lock rule: only a fresh latest check that is not BLOCK, and justified when WARNING, allows it")
    void lockTriggerFollowsTheLatestSafetyCheck() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor);
        medication("TH-PARA", "Paracetamol 500mg", "Paracetamol");
        String prescriptionId = createParacetamolDraft(encounterId, doctor);
        String doctorId = doctor.staff().getStaffId();
        Instant draftSavedAt = jdbc.queryForObject(
                "SELECT updated_at FROM prescription WHERE prescription_id = ?", Timestamp.class, prescriptionId)
                .toInstant();

        // A check older than the latest draft edit does not count.
        insertSafetyCheck(prescriptionId, doctorId, "KTAT-T-0001", draftSavedAt.minusSeconds(5), "ALLOW", null);
        assertDirectLockRefused(prescriptionId);

        // An ALLOW recorded after the edit is overridden by a newer BLOCK: only the latest check counts.
        insertSafetyCheck(prescriptionId, doctorId, "KTAT-T-0002", draftSavedAt.plusSeconds(1), "ALLOW", null);
        insertSafetyCheck(prescriptionId, doctorId, "KTAT-T-0003", draftSavedAt.plusSeconds(2), "BLOCK", null);
        assertDirectLockRefused(prescriptionId);

        // A WARNING needs a justification of at least 5 characters once trimmed.
        insertSafetyCheck(prescriptionId, doctorId, "KTAT-T-0004", draftSavedAt.plusSeconds(3), "WARNING", null);
        assertDirectLockRefused(prescriptionId);
        insertSafetyCheck(prescriptionId, doctorId, "KTAT-T-0005", draftSavedAt.plusSeconds(4), "WARNING", "   ab   ");
        assertDirectLockRefused(prescriptionId);

        insertSafetyCheck(prescriptionId, doctorId, "KTAT-T-0006", draftSavedAt.plusSeconds(5), "WARNING",
                "Theo dõi sát phản ứng da");
        assertThat(jdbc.update("UPDATE prescription SET status = 'LOCKED' WHERE prescription_id = ?", prescriptionId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Retried requests change nothing: same draft, same lines, replayed lock, replacement and cancel")
    void retriedRequestsAreSafe() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor);
        medication("TH-PARA", "Paracetamol 500mg", "Paracetamol");
        String createUrl = "/api/v1/encounters/" + encounterId + "/prescriptions";
        String createKey = UUID.randomUUID().toString();

        // First save, then the same request again: one prescription, answered 200 as a replay
        String prescriptionId = dataOf(send(doctor, post(createUrl), createKey, draftBody(10))
                .andExpect(status().isCreated())).path("prescriptionId").asString();
        send(doctor, post(createUrl), createKey, draftBody(10))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.prescriptionId").value(prescriptionId));
        send(doctor, post(createUrl), createKey, draftBody(20))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("RX_017"));
        assertThat(count("SELECT count(*) FROM prescription WHERE encounter_id = ?", encounterId)).isEqualTo(1);

        // A save that adds a line, sent twice: the second keeps the line and leaves the safety check fresh
        String url = "/api/v1/prescriptions/" + prescriptionId;
        String firstLineId = jdbc.queryForObject(
                "SELECT detail_id FROM prescription_detail WHERE prescription_id = ?", String.class, prescriptionId);
        String twoLines = "{\"lines\":[" + lineJson(firstLineId, 10) + "," + lineJson(null, 5) + "]}";
        JsonNode firstSave = dataOf(send(doctor, put(url), null, twoLines).andExpect(status().isOk()));
        send(doctor, post(url + "/safety-check"), null, "{}").andExpect(status().isOk());
        JsonNode retriedSave = dataOf(send(doctor, put(url), null, twoLines).andExpect(status().isOk()));
        assertThat(retriedSave.path("lines")).isEqualTo(firstSave.path("lines"));
        mockMvc.perform(get(url + "/safety-check").header("Authorization", "Bearer " + doctor.token()))
                .andExpect(jsonPath("$.data.stale").value(false));

        // Lock twice
        send(doctor, post(url + "/lock"), null, "{}")
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        send(doctor, post(url + "/lock"), null, "{}")
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.status").value("LOCKED"));

        // Replace twice with one key, then cancel the replacement twice
        String replaceKey = UUID.randomUUID().toString();
        String reason = "{\"replacementReason\":\"Đổi thuốc theo diễn tiến\"}";
        String replacementId = dataOf(send(doctor, post(url + "/replace"), replaceKey, reason)
                .andExpect(status().isCreated())).path("prescriptionId").asString();
        send(doctor, post(url + "/replace"), replaceKey, reason)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prescriptionId").value(replacementId));
        String cancelUrl = "/api/v1/prescriptions/" + replacementId + "/cancel";
        send(doctor, post(cancelUrl), null, "{}").andExpect(status().isOk());
        send(doctor, post(cancelUrl), null, "{}")
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));

        assertThat(count("SELECT count(*) FROM prescription WHERE encounter_id = ?", encounterId)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM system_audit_log WHERE target_id = ? AND action_type = 'LOCK' "
                + "AND outcome = 'SUCCESS'", prescriptionId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Identical first saves sent at the same time create one prescription and answer both with it")
    void concurrentIdenticalFirstSavesCreateOnePrescription() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor);
        medication("TH-PARA", "Paracetamol 500mg", "Paracetamol");
        String createUrl = "/api/v1/encounters/" + encounterId + "/prescriptions";
        String createKey = UUID.randomUUID().toString();
        Callable<Integer> firstSave = () -> send(doctor, post(createUrl), createKey, draftBody(10))
                .andReturn().getResponse().getStatus();

        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (Future<Integer> answer : executor.invokeAll(List.of(firstSave, firstSave))) {
                statuses.add(answer.get());
            }
        }

        assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        assertThat(count("SELECT count(*) FROM prescription WHERE encounter_id = ?", encounterId)).isEqualTo(1);
    }

    private ResultActions send(Doctor doctor, MockHttpServletRequestBuilder request, String idempotencyKey,
                               String body) throws Exception {
        request.header("Authorization", "Bearer " + doctor.token())
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }

    private JsonNode dataOf(ResultActions answer) throws Exception {
        return objectMapper.readTree(answer.andReturn().getResponse().getContentAsString()).path("data");
    }

    private int count(String sql, Object argument) {
        return jdbc.queryForObject(sql, Integer.class, argument);
    }

    private static String draftBody(int quantity) {
        return "{\"lines\":[" + lineJson(null, quantity) + "]}";
    }

    private static String lineJson(String detailId, int quantity) {
        String id = detailId == null ? "" : "\"detailId\":\"" + detailId + "\",";
        return "{" + id + "\"medicationId\":\"TH-PARA\",\"quantity\":" + quantity
                + ",\"dosageInstructions\":\"1 viên/lần\",\"administrationRoute\":\"Đường uống\","
                + "\"usageFrequency\":\"Sáng tối\",\"durationDays\":5}";
    }

    private String createParacetamolDraft(String encounterId, Doctor doctor) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/prescriptions")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "lines": [{
                                    "medicationId": "TH-PARA",
                                    "quantity": 10,
                                    "dosageInstructions": "1 viên/lần",
                                    "administrationRoute": "Đường uống",
                                    "usageFrequency": "Sáng tối",
                                    "durationDays": 5
                                  }]
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("prescriptionId").asString();
    }

    private void insertSafetyCheck(String prescriptionId, String doctorId, String checkId, Instant evaluatedAt,
                                   String decision, String justification) {
        jdbc.update("INSERT INTO medication_safety_check (check_id, prescription_id, doctor_id, evaluation_date_time, "
                        + "system_decision, clinical_justification) VALUES (?, ?, ?, ?, ?, ?)",
                checkId, prescriptionId, doctorId, Timestamp.from(evaluatedAt), decision, justification);
    }

    private void assertDirectLockRefused(String prescriptionId) {
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE prescription SET status = 'LOCKED' WHERE prescription_id = ?", prescriptionId))
                .isInstanceOf(DataAccessException.class);
    }

    private void medication(String id, String name, String activeIngredient) {
        medicationRepository.save(Medication.builder()
                .medicationId(id)
                .medicationCode(id)
                .commercialName(name)
                .activeIngredient(activeIngredient)
                .dosageStrength("500mg")
                .unitOfMeasure("viên")
                .administrationRoute("Đường uống")
                .dosageForm("Viên nén")
                .isActive(true)
                .build());
    }

    private record Doctor(UserAccount user, MedicalStaff staff, String token) {}

    private Doctor doctor() {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID())
                .username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used")
                .role("DOCTOR")
                .isActive(true)
                .build());
        MedicalStaff staff = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID())
                .account(user)
                .fullName("BS. Test")
                .dateOfBirth(LocalDate.of(1980, 1, 1))
                .gender("MALE")
                .phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street")
                .role("DOCTOR")
                .build());
        String token = jwtTokenService.issueAccessToken(user.getUserId(), "DOCTOR", "ses_" + UUID.randomUUID(), List.of());
        return new Doctor(user, staff, token);
    }

    private String newPatient() {
        String patientId = "pat_" + UUID.randomUUID();
        new TransactionTemplate(transactionManager).execute(status -> {
            Patient patient = Patient.builder()
                    .patientId(patientId)
                    .fullName("Test Patient")
                    .dateOfBirth(LocalDate.of(1990, 1, 1))
                    .gender("FEMALE")
                    .phoneNumber("enc_" + UUID.randomUUID())
                    .address("2 Test Street")
                    .emergencyContactName("Test Contact")
                    .emergencyContactPhone("enc_" + UUID.randomUUID())
                    .build();
            entityManager.persist(patient);
            entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build());
            return null;
        });
        return patientId;
    }

    private String newEncounter(String patientId, Doctor doctor) {
        String encounterId = "enc_" + UUID.randomUUID();
        new TransactionTemplate(transactionManager).execute(status -> {
            entityManager.persist(ClinicalEncounter.builder()
                    .encounterId(encounterId)
                    .patient(entityManager.getReference(Patient.class, patientId))
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .doctor(entityManager.getReference(MedicalStaff.class, doctor.staff().getStaffId()))
                    .chiefComplaint("Sốt cao")
                    .status("IN_PROGRESS")
                    .build());
            return null;
        });
        return encounterId;
    }
}
