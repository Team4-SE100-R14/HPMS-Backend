package com.hpms.integration.encounter;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.consultation.ClinicalAddendum;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Prescription;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.consultation.ClinicalAddendumRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.security.token.JwtTokenService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-EXAM-03 (sign-off and lock) and UC-EXAM-04 (addenda) end to end: real tokens, a real PostgreSQL with the
 * immutability triggers, real audit rows.
 */
class EncounterSignOffIntegrationTest extends AbstractIntegrationTest {

    private static final String CONCLUSION = "Theo dõi huyết áp tại nhà, tái khám sau 2 tuần";
    private static final String ADDENDUM = "{\"content\":\"Bổ sung: bệnh nhân báo thêm chóng mặt buổi sáng\","
            + "\"reason\":\"Bệnh nhân gọi lại\"}";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private ClinicalEncounterRepository encounterRepository;
    @Autowired private ClinicalAddendumRepository addendumRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    // ------------------------------------------------------------------
    // Sign-off
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Signing off should complete and lock the encounter, stamp it and audit the lock without clinical text")
    void signOffLocks() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        signOff(doctor, encounterId, CONCLUSION)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true));

        ClinicalEncounter saved = encounterRepository.findById(encounterId).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo("COMPLETED");
        assertThat(saved.getIsLocked()).isTrue();
        assertThat(saved.getCompletionTime()).isNotNull();
        assertThat(saved.getLockedAt()).isNotNull();
        assertThat(saved.getTreatmentConclusion()).isEqualTo(CONCLUSION);

        assertThat(audits("LOCK", encounterId)).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).doesNotContain(CONCLUSION).doesNotContain("Sốt");
        });
    }

    @Test
    @DisplayName("A disposition sent with the sign-off should be stored; none leaves it empty; an unknown one is a 400")
    void signOffDisposition() throws Exception {
        Doctor doctor = doctor();
        String withDisposition = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        String without = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        String unknown = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        mockMvc.perform(post("/api/v1/encounters/" + withDisposition + "/sign-off")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"treatmentConclusion\":\"" + CONCLUSION + "\","
                                + "\"disposition\":\"OUTPATIENT_COMPLETED\"}"))
                .andExpect(status().isOk());
        signOff(doctor, without, CONCLUSION).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/encounters/" + unknown + "/sign-off")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"treatmentConclusion\":\"" + CONCLUSION + "\","
                                + "\"disposition\":\"HOME\"}"))
                .andExpect(status().isBadRequest());

        assertThat(encounterRepository.findById(withDisposition).orElseThrow().getDisposition())
                .isEqualTo("OUTPATIENT_COMPLETED");
        assertThat(encounterRepository.findById(without).orElseThrow().getDisposition()).isNull();
        assertThat(encounterRepository.findById(unknown).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("Signing the same encounter again should be refused with 409 and leave the first signature alone")
    void signTwice() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());
        signOff(doctor, encounterId, "Kết luận khác").andExpect(status().isConflict());

        assertThat(encounterRepository.findById(encounterId).orElseThrow().getTreatmentConclusion())
                .isEqualTo(CONCLUSION);
    }

    @Test
    @DisplayName("A missing diagnosis or conclusion should block the sign-off and leave the encounter open")
    void incompleteIsBlocked() throws Exception {
        Doctor doctor = doctor();
        String noDiagnosis = newEncounter(newPatient(), doctor, "IN_PROGRESS", false);
        String complete = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        signOff(doctor, noDiagnosis, CONCLUSION).andExpect(status().isUnprocessableEntity());
        signOff(doctor, complete, "  ").andExpect(status().isUnprocessableEntity());

        assertThat(encounterRepository.findById(noDiagnosis).orElseThrow().getIsLocked()).isFalse();
        assertThat(encounterRepository.findById(complete).orElseThrow().getIsLocked()).isFalse();
    }

    @Test
    @DisplayName("An unfinished paraclinical order or a draft prescription should block the sign-off")
    void openWorkIsBlocked() throws Exception {
        Doctor doctor = doctor();
        String withOrder = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        String withDraft = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        inTransaction(() -> {
            entityManager.persist(ParaclinicalOrder.builder().orderId("ord_" + UUID.randomUUID())
                    .encounter(entityManager.getReference(ClinicalEncounter.class, withOrder))
                    .overallStatus("PROCESSING").build());
            entityManager.persist(Prescription.builder().prescriptionId("rx_" + UUID.randomUUID())
                    .encounter(entityManager.getReference(ClinicalEncounter.class, withDraft))
                    .doctor(entityManager.getReference(MedicalStaff.class, doctor.staff().getStaffId()))
                    .status("DRAFT").build());
            return null;
        });

        signOff(doctor, withOrder, CONCLUSION).andExpect(status().isConflict());
        signOff(doctor, withDraft, CONCLUSION).andExpect(status().isConflict());

        assertThat(encounterRepository.findById(withOrder).orElseThrow().getIsLocked()).isFalse();
        assertThat(encounterRepository.findById(withDraft).orElseThrow().getIsLocked()).isFalse();
    }

    @Test
    @DisplayName("Only the examining doctor may sign off; the refusal should be audited as a failure")
    void onlyExaminingDoctorSigns() throws Exception {
        Doctor owner = doctor();
        Doctor other = doctor();
        String encounterId = newEncounter(newPatient(), owner, "IN_PROGRESS", true);

        signOff(other, encounterId, CONCLUSION).andExpect(status().isForbidden());

        assertThat(encounterRepository.findById(encounterId).orElseThrow().getIsLocked()).isFalse();
        assertThat(audits("LOCK", encounterId)).singleElement()
                .satisfies(entry -> assertThat(entry.getOutcome()).isEqualTo("FAILURE"));
    }

    @Test
    @DisplayName("A nurse should be refused by role")
    void nurseIsRefused() throws Exception {
        Doctor owner = doctor();
        String encounterId = newEncounter(newPatient(), owner, "IN_PROGRESS", true);
        String nurse = token(account("NURSE"), "NURSE");

        mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/sign-off")
                        .header("Authorization", "Bearer " + nurse)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"treatmentConclusion\":\"" + CONCLUSION + "\"}"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Addenda
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The examining doctor should add an addendum with an ADD-YY-xxxx code and leave the encounter as signed")
    void examiningDoctorAddsAddendum() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());
        ClinicalEncounter signed = encounterRepository.findById(encounterId).orElseThrow();

        addAddendum(doctor, encounterId, ADDENDUM)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.addendumId").value(org.hamcrest.Matchers.matchesPattern("ADD-\\d{2}-\\d{4}")));

        List<ClinicalAddendum> saved = addendumRepository.findAll();
        assertThat(saved).singleElement().satisfies(addendum -> assertThat(addendum.getIsLocked()).isTrue());
        ClinicalEncounter after = encounterRepository.findById(encounterId).orElseThrow();
        assertThat(after.getLockedAt()).isEqualTo(signed.getLockedAt());
        assertThat(after.getTreatmentConclusion()).isEqualTo(CONCLUSION);
        assertThat(audits("ADD", saved.get(0).getAddendumId())).hasSize(1);

        mockMvc.perform(get("/api/v1/encounters/" + encounterId + "/addenda")
                        .header("Authorization", "Bearer " + doctor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    @DisplayName("An addendum should be refused while the encounter is not yet locked")
    void addendumNeedsLockedEncounter() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        addAddendum(doctor, encounterId, ADDENDUM).andExpect(status().isConflict());

        assertThat(addendumRepository.count()).isZero();
    }

    @Test
    @DisplayName("Too short a content or reason should be rejected before anything is saved")
    void addendumLengths() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());

        addAddendum(doctor, encounterId, "{\"content\":\"ngắn\",\"reason\":\"Bệnh nhân gọi lại\"}")
                .andExpect(status().isBadRequest());
        addAddendum(doctor, encounterId, "{\"content\":\"Nội dung đủ dài để hợp lệ\",\"reason\":\"abc\"}")
                .andExpect(status().isBadRequest());

        assertThat(addendumRepository.count()).isZero();
    }

    @Test
    @DisplayName("Another doctor treating the same patient may add one, until signing their own encounter")
    void otherDoctorAccessEndsWhenTheirEncounterIsSigned() throws Exception {
        Doctor owner = doctor();
        Doctor other = doctor();
        String patientId = newPatient();
        String lockedByOwner = newEncounter(patientId, owner, "IN_PROGRESS", true);
        signOff(owner, lockedByOwner, CONCLUSION).andExpect(status().isOk());
        String otherEncounter = newEncounter(patientId, other, "IN_PROGRESS", true);

        addAddendum(other, lockedByOwner, ADDENDUM).andExpect(status().isCreated());

        signOff(other, otherEncounter, CONCLUSION).andExpect(status().isOk());

        addAddendum(other, lockedByOwner, ADDENDUM).andExpect(status().isForbidden());
        addAddendum(owner, lockedByOwner, ADDENDUM).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("A doctor whose only encounter with the patient is still waiting, or who treats another patient, is refused")
    void waitingOrUnrelatedDoctorIsRefused() throws Exception {
        Doctor owner = doctor();
        Doctor waiting = doctor();
        Doctor unrelated = doctor();
        String patientId = newPatient();
        String locked = newEncounter(patientId, owner, "IN_PROGRESS", true);
        signOff(owner, locked, CONCLUSION).andExpect(status().isOk());
        newEncounter(patientId, waiting, "WAITING", false);
        newEncounter(newPatient(), unrelated, "IN_PROGRESS", false);

        addAddendum(waiting, locked, ADDENDUM).andExpect(status().isForbidden());
        addAddendum(unrelated, locked, ADDENDUM).andExpect(status().isForbidden());

        assertThat(addendumRepository.count()).isZero();
    }

    // ------------------------------------------------------------------
    // Database triggers
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The database itself should refuse to change or delete a locked encounter or any addendum")
    void triggersProtectLockedRows() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());
        addAddendum(doctor, encounterId, ADDENDUM).andExpect(status().isCreated());
        String addendumId = addendumRepository.findAll().get(0).getAddendumId();

        assertRefused(() -> jdbc.update(
                "UPDATE clinical_encounter SET treatment_conclusion = 'đổi' WHERE encounter_id = ?", encounterId));
        assertRefused(() -> jdbc.update(
                "UPDATE clinical_encounter SET is_locked = FALSE WHERE encounter_id = ?", encounterId));
        assertRefused(() -> jdbc.update("DELETE FROM clinical_encounter WHERE encounter_id = ?", encounterId));
        assertRefused(() -> jdbc.update(
                "UPDATE clinical_addendum SET addendum_content = 'đổi' WHERE addendum_id = ?", addendumId));
        assertRefused(() -> jdbc.update("DELETE FROM clinical_addendum WHERE addendum_id = ?", addendumId));

        assertThat(encounterRepository.findById(encounterId).orElseThrow().getTreatmentConclusion())
                .isEqualTo(CONCLUSION);
    }

    @Test
    @DisplayName("An open encounter should stay editable at the database level")
    void openEncounterStaysEditable() {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        int updated = jdbc.update(
                "UPDATE clinical_encounter SET clinical_symptoms = 'cập nhật' WHERE encounter_id = ?", encounterId);

        assertThat(updated).isEqualTo(1);
    }

    // ------------------------------------------------------------------
    // Idempotent addenda
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Retrying an addendum with the same key should return the first one and add no second")
    void retryDoesNotDuplicate() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());
        String key = UUID.randomUUID().toString();

        addAddendum(doctor, encounterId, ADDENDUM, key).andExpect(status().isCreated());
        addAddendum(doctor, encounterId, ADDENDUM, key)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.addendumId").value(addendumRepository.findAll().get(0).getAddendumId()));

        assertThat(addendumRepository.count()).isEqualTo(1);
        assertThat(audits("ADD", addendumRepository.findAll().get(0).getAddendumId())).hasSize(1);
    }

    @Test
    @DisplayName("Two identical requests arriving at the same moment should still make exactly one addendum")
    void simultaneousDuplicatesMakeOne() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());
        String key = UUID.randomUUID().toString();

        List<Integer> statuses = inParallel(2, () -> addAddendum(doctor, encounterId, ADDENDUM, key)
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        assertThat(addendumRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("The same key with different content should be refused with 422, and a new key adds a second addendum")
    void keyReuseAndNewKey() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());
        String key = UUID.randomUUID().toString();
        addAddendum(doctor, encounterId, ADDENDUM, key).andExpect(status().isCreated());

        addAddendum(doctor, encounterId,
                "{\"content\":\"Một nội dung hoàn toàn khác\",\"reason\":\"Lý do khác\"}", key)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CLI_012"));
        addAddendum(doctor, encounterId, ADDENDUM, UUID.randomUUID().toString()).andExpect(status().isCreated());

        assertThat(addendumRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("A request without a usable key should be 400 CLI_011")
    void missingKey() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/addenda")
                        .header("Authorization", "Bearer " + doctor.token())
                        .contentType(MediaType.APPLICATION_JSON).content(ADDENDUM))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("CLI_011"));
        addAddendum(doctor, encounterId, ADDENDUM, "short").andExpect(status().isBadRequest());

        assertThat(addendumRepository.count()).isZero();
    }

    // ------------------------------------------------------------------
    // State machine (HPMS-7. State Machine Diagram, PhieuKham)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("An encounter awaiting lab results should not be signed off until the doctor is back in progress")
    void cannotSignFromAwaitingLab() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "AWAITING_LAB", true);

        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isConflict());
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getIsLocked()).isFalse();

        jdbc.update("UPDATE clinical_encounter SET status = 'IN_PROGRESS' WHERE encounter_id = ?", encounterId);
        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A waiting encounter cannot be signed off")
    void cannotSignFromWaiting() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "WAITING", true);

        signOff(doctor, encounterId, CONCLUSION).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("The database should allow only the transitions of the state machine")
    void transitionsFollowTheDiagram() {
        Doctor doctor = doctor();
        String waiting = newEncounter(newPatient(), doctor, "WAITING", true);
        String inProgress = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        String awaitingLab = newEncounter(newPatient(), doctor, "AWAITING_LAB", true);

        assertRefused(() -> setStatus(waiting, "COMPLETED"));
        assertRefused(() -> setStatus(waiting, "AWAITING_LAB"));
        assertRefused(() -> setStatus(inProgress, "WAITING"));
        assertRefused(() -> setStatus(awaitingLab, "WAITING"));
        assertRefused(() -> jdbc.update("UPDATE clinical_encounter SET status = 'COMPLETED', is_locked = TRUE, "
                + "completion_time = now(), locked_at = now() WHERE encounter_id = ?", awaitingLab));

        setStatus(waiting, "IN_PROGRESS");
        setStatus(inProgress, "AWAITING_LAB");
        setStatus(awaitingLab, "IN_PROGRESS");
        assertThat(encounterRepository.findById(waiting).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("Only the 24-hour auto-lock may complete an encounter from an open state other than IN_PROGRESS")
    void autoLockMayCompleteFromAnyOpenState() {
        Doctor doctor = doctor();
        String waiting = newEncounter(newPatient(), doctor, "WAITING", false);

        int updated = jdbc.update("UPDATE clinical_encounter SET status = 'COMPLETED', is_locked = TRUE, "
                + "completion_time = now(), locked_at = now(), closure_note = 'AUTO_LOCKED_24H_INACTIVITY' "
                + "WHERE encounter_id = ?", waiting);

        assertThat(updated).isEqualTo(1);
    }

    @Test
    @DisplayName("The lock flag should always mirror the status, and a completed encounter should carry its stamps")
    void lockFlagMirrorsStatus() {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        assertRefused(() -> jdbc.update("UPDATE clinical_encounter SET is_locked = TRUE WHERE encounter_id = ?",
                encounterId));
        assertRefused(() -> jdbc.update(
                "UPDATE clinical_encounter SET status = 'COMPLETED', is_locked = TRUE WHERE encounter_id = ?",
                encounterId));
        assertRefused(() -> jdbc.update("UPDATE clinical_encounter SET status = 'COMPLETED', is_locked = FALSE, "
                + "completion_time = now(), locked_at = now() WHERE encounter_id = ?", encounterId));
    }

    @Test
    @DisplayName("Nothing can be added to a locked encounter except an addendum, and an addendum needs the lock")
    void insertsFollowTheLock() throws Exception {
        Doctor doctor = doctor();
        String open = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        String locked = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        signOff(doctor, locked, CONCLUSION).andExpect(status().isOk());

        assertRefused(() -> inTransaction(() -> {
            entityManager.persist(Prescription.builder().prescriptionId("rx_" + UUID.randomUUID())
                    .encounter(entityManager.getReference(ClinicalEncounter.class, locked))
                    .doctor(entityManager.getReference(MedicalStaff.class, doctor.staff().getStaffId())).build());
            return null;
        }));
        assertRefused(() -> inTransaction(() -> {
            entityManager.persist(ParaclinicalOrder.builder().orderId("ord_" + UUID.randomUUID())
                    .encounter(entityManager.getReference(ClinicalEncounter.class, locked)).build());
            return null;
        }));
        assertRefused(() -> jdbc.update("INSERT INTO clinical_addendum (addendum_id, encounter_id, addendum_content, "
                + "reason_for_addendum, created_by_doctor_id) VALUES (?, ?, 'nội dung đủ dài', 'lý do', ?)",
                "ADD-99-0001", open, doctor.staff().getStaffId()));
    }

    @Test
    @DisplayName("Two sign-offs of the same encounter at once should give one 200 and one 409")
    void simultaneousSignOffs() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);

        List<Integer> statuses = inParallel(2, () -> signOff(doctor, encounterId, CONCLUSION)
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(audits("LOCK", encounterId)).filteredOn(entry -> "SUCCESS".equals(entry.getOutcome())).hasSize(1);
    }

    @Test
    @DisplayName("A draft prescription added while the sign-off waits for its lock should still block the sign-off")
    void draftAddedDuringSignOffIsNotMissed() throws Exception {
        Doctor doctor = doctor();
        String encounterId = newEncounter(newPatient(), doctor, "IN_PROGRESS", true);
        java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

        // a prescription insert is in progress: it holds the encounter row FOR SHARE until it commits
        java.util.concurrent.CompletableFuture<Void> insert = java.util.concurrent.CompletableFuture.runAsync(() ->
                inTransaction(() -> {
                    entityManager.persist(Prescription.builder().prescriptionId("rx_" + UUID.randomUUID())
                            .encounter(entityManager.getReference(ClinicalEncounter.class, encounterId))
                            .doctor(entityManager.getReference(MedicalStaff.class, doctor.staff().getStaffId()))
                            .status("DRAFT").build());
                    entityManager.flush();
                    holding.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return null;
                }));
        assertThat(holding.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        // the sign-off starts now: it waits for the insert, then must see the draft
        java.util.concurrent.CompletableFuture<Integer> sign = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return signOff(doctor, encounterId, CONCLUSION).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        Thread.sleep(500);
        release.countDown();
        insert.get(10, java.util.concurrent.TimeUnit.SECONDS);

        assertThat(sign.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(409);
        assertThat(encounterRepository.findById(encounterId).orElseThrow().getIsLocked()).isFalse();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private record Doctor(UserAccount user, MedicalStaff staff, String token) {
    }

    private void setStatus(String encounterId, String status) {
        jdbc.update("UPDATE clinical_encounter SET status = ? WHERE encounter_id = ?", status, encounterId);
    }

    /** Runs {@code count} copies of the call at the same moment and returns what each returned. */
    private static <T> List<T> inParallel(int count, java.util.concurrent.Callable<T> call) throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(count);
        try {
            java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(count);
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<T>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return call.call();
                }));
            }
            ready.await();
            go.countDown();
            List<T> results = new java.util.ArrayList<>();
            for (java.util.concurrent.Future<T> future : futures) {
                results.add(future.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static void assertRefused(org.assertj.core.api.ThrowableAssert.ThrowingCallable change) {
        assertThatThrownBy(change).isInstanceOf(DataAccessException.class);
    }

    private ResultActions signOff(Doctor doctor, String encounterId, String conclusion) throws Exception {
        return mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/sign-off")
                .header("Authorization", "Bearer " + doctor.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"treatmentConclusion\":\"" + conclusion + "\"}"));
    }

    private ResultActions addAddendum(Doctor doctor, String encounterId, String body) throws Exception {
        return addAddendum(doctor, encounterId, body, UUID.randomUUID().toString());
    }

    private ResultActions addAddendum(Doctor doctor, String encounterId, String body, String key) throws Exception {
        return mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/addenda")
                .header("Authorization", "Bearer " + doctor.token())
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private List<SystemAuditLog> audits(String action, String targetId) {
        return auditLogRepository.findAll().stream()
                .filter(entry -> action.equals(entry.getActionType()) && targetId.equals(entry.getTargetId()))
                .toList();
    }

    private UserAccount account(String role) {
        return userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
    }

    private String token(UserAccount user, String role) {
        return jwtTokenService.issueAccessToken(user.getUserId(), role, "ses_" + UUID.randomUUID(), List.of());
    }

    private Doctor doctor() {
        UserAccount user = account("DOCTOR");
        MedicalStaff staff = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(user).fullName("Dr. Test")
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role("DOCTOR").build());
        return new Doctor(user, staff, token(user, "DOCTOR"));
    }

    private String newPatient() {
        String patientId = "pat_" + UUID.randomUUID();
        inTransaction(() -> {
            Patient patient = Patient.builder()
                    .patientId(patientId).fullName("Test Patient")
                    .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE")
                    .phoneNumber("enc_" + UUID.randomUUID()).address("2 Test Street")
                    .emergencyContactName("Test Contact").emergencyContactPhone("enc_" + UUID.randomUUID())
                    .build();
            entityManager.persist(patient);
            entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build());
            return null;
        });
        return patientId;
    }

    /** An encounter in the given status; {@code ready} gives it symptoms and a final ICD-10 diagnosis. */
    private String newEncounter(String patientId, Doctor doctor, String status, boolean ready) {
        String encounterId = "enc_" + UUID.randomUUID();
        inTransaction(() -> {
            ClinicalEncounter.ClinicalEncounterBuilder builder = ClinicalEncounter.builder()
                    .encounterId(encounterId)
                    .patient(entityManager.getReference(Patient.class, patientId))
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .doctor(entityManager.getReference(MedicalStaff.class, doctor.staff().getStaffId()))
                    .chiefComplaint("Sốt cao").status(status);
            if (ready) {
                Icd10Diagnosis diagnosis = entityManager.find(Icd10Diagnosis.class, "I10");
                if (diagnosis == null) {
                    diagnosis = Icd10Diagnosis.builder().icd10Code("I10")
                            .diseaseNameVi("Bệnh tăng huyết áp vô căn (nguyên phát)").build();
                    entityManager.persist(diagnosis);
                }
                builder.clinicalSymptoms("Đau đầu, chóng mặt, huyết áp 160/100").finalDiagnosis(diagnosis);
            }
            entityManager.persist(builder.build());
            return null;
        });
        return encounterId;
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }
}
