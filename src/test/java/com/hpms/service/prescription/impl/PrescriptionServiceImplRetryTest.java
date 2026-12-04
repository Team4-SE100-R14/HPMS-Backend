package com.hpms.service.prescription.impl;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.prescription.LockPrescriptionRequest;
import com.hpms.dto.request.prescription.PrescriptionLineRequest;
import com.hpms.dto.request.prescription.ReplacePrescriptionRequest;
import com.hpms.dto.request.prescription.SavePrescriptionRequest;
import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.MedicationSafetyCheck;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.enums.SafetyDecision;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.prescription.MedicationRepository;
import com.hpms.repository.prescription.MedicationSafetyCheckRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Requests sent again: a retry of what already happened does nothing twice, anything else keeps its refusal. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PrescriptionServiceImplRetryTest {

    private static final Instant NOW = Instant.parse("2026-11-28T03:20:00Z");
    private static final Instant SAVED_EARLIER = NOW.minusSeconds(600);
    private static final String ENCOUNTER = "PK-26-0089";
    private static final String PRESCRIPTION = "DT-26-0087";
    private static final String KEY = "0f8b2c4e-9a1d-4c7e";
    private static final String JUSTIFICATION = "Đã cân nhắc lợi ích điều trị";

    @Mock private PrescriptionRepository prescriptionRepository;
    @Mock private PrescriptionDetailRepository detailRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private MedicationSafetyCheckRepository safetyCheckRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private PrescriptionServiceImpl service;
    private ClinicalEncounter encounter;
    private MedicalStaff doctor;
    private Medication amlodipine;
    private Medication paracetamol;
    private final Caller caller = new Caller("usr_doctor", "DOCTOR", Set.of("DEP_OUTPATIENT"));
    private final Caller otherDoctor = new Caller("usr_other", "DOCTOR", Set.of("DEP_OUTPATIENT"));

    @BeforeEach
    void setUp() {
        doctor = MedicalStaff.builder().staffId("NV-26-0002").fullName("Trần Minh Khoa").build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER)
                .patient(Patient.builder().patientId("BN-26-0901").build()).doctor(doctor)
                .status("IN_PROGRESS").isLocked(false).build();
        amlodipine = medication("TH-0001", "Amlodipine");
        paracetamol = medication("TH-0007", "Paracetamol");

        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.of("NV-26-0002"));
        when(medicalStaffRepository.findStaffIdByAccountId("usr_other")).thenReturn(Optional.of("NV-26-0099"));
        when(encounterRepository.findByIdForUpdate(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(prescriptionRepository.findByEncounter_EncounterIdAndStatus(anyString(), anyString()))
                .thenReturn(Optional.empty());
        when(prescriptionRepository.findStandingByEncounterId(anyString(), anyString())).thenReturn(List.of());
        when(prescriptionRepository.saveAndFlush(any(Prescription.class))).thenAnswer(call -> call.getArgument(0));
        when(medicationRepository.findAllById(anyIterable())).thenReturn(List.of(amlodipine, paracetamol));
        when(codeGenerator.next("DT")).thenReturn(PRESCRIPTION);
        when(detailRepository.findByPrescriptionIds(anyCollection())).thenReturn(List.of());
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        service = new PrescriptionServiceImpl(prescriptionRepository, detailRepository, encounterRepository,
                medicationRepository, safetyCheckRepository,
                new EncounterAccessPolicy(medicalStaffRepository, encounterRepository),
                codeGenerator, audit, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    // ------------------------------------------------------------------
    // First save with a key
    // ------------------------------------------------------------------

    @Test
    @DisplayName("First save with a key keeps the key and a fingerprint of the request on the prescription")
    void firstSaveKeepsKeyAndFingerprint() {
        Idempotent<PrescriptionResponse> created =
                service.createDraft(caller, ENCOUNTER, draftRequest(30), KEY);

        assertThat(created.replayed()).isFalse();
        Prescription stored = storedPrescription();
        assertThat(stored.getIdempotencyKey()).isEqualTo(KEY);
        assertThat(stored.getRequestFingerprint()).hasSize(64);
    }

    @Test
    @DisplayName("First save without a key stores neither and never looks one up")
    void firstSaveWithoutKey() {
        service.createDraft(caller, ENCOUNTER, draftRequest(30), null);

        assertThat(storedPrescription().getIdempotencyKey()).isNull();
        assertThat(storedPrescription().getRequestFingerprint()).isNull();
        verify(prescriptionRepository, never()).findByEncounter_EncounterIdAndIdempotencyKey(anyString(), anyString());
    }

    @Test
    @DisplayName("The same first save sent again returns the first draft: no new code, row or audit entry")
    void retriedFirstSaveIsReplayed() {
        givenFirstSaveAlreadyDone();

        Idempotent<PrescriptionResponse> retried = service.createDraft(caller, ENCOUNTER, draftRequest(30), KEY);

        assertThat(retried.replayed()).isTrue();
        assertThat(retried.body().prescriptionId()).isEqualTo(PRESCRIPTION);
        verify(codeGenerator, times(1)).next("DT");
        verify(prescriptionRepository, times(1)).saveAndFlush(any(Prescription.class));
        verify(audit, times(1)).record(any(), eq("ADD"), any(), any(), anyString());
    }

    @Test
    @DisplayName("A retry is answered even if a medication was withdrawn since the first save")
    void retryIsAnsweredBeforeMedicationsAreCheckedAgain() {
        givenFirstSaveAlreadyDone();
        amlodipine.setIsActive(false);

        assertThat(service.createDraft(caller, ENCOUNTER, draftRequest(30), KEY).replayed()).isTrue();
    }

    @Test
    @DisplayName("A retry still succeeds after the visit was signed")
    void retryIsAnsweredAfterTheVisitMovedOn() {
        givenFirstSaveAlreadyDone();
        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);

        assertThat(service.createDraft(caller, ENCOUNTER, draftRequest(30), KEY).replayed()).isTrue();
    }

    @Test
    @DisplayName("The same key with another content is refused with RX_017 and audited")
    void keyReusedForOtherContentIsRefused() {
        givenFirstSaveAlreadyDone();

        assertRefused(() -> service.createDraft(caller, ENCOUNTER, draftRequest(60), KEY), "RX_017");
        verify(audit).recordRefusal(eq("usr_doctor"), eq("ADD"), eq("prescription"), eq(ENCOUNTER), anyString());
    }

    @Test
    @DisplayName("Another doctor sending the key is refused: a replay never shows a prescription to a stranger")
    void replayIsOnlyForTheDoctorOfTheVisit() {
        givenFirstSaveAlreadyDone();

        assertRefused(() -> service.createDraft(otherDoctor, ENCOUNTER, draftRequest(30), KEY), "CLI_004");
    }

    @Test
    @DisplayName("Two identical first saves at once: the second finds the draft under the lock and rolls back")
    void concurrentFirstSaveIsReplayedAndRolledBack() {
        service.createDraft(caller, ENCOUNTER, draftRequest(30), KEY);
        Prescription winner = storedPrescription();
        // not there yet when first looked up, there once the visit's lock was obtained
        when(prescriptionRepository.findByEncounter_EncounterIdAndIdempotencyKey(ENCOUNTER, KEY))
                .thenReturn(Optional.empty(), Optional.of(winner));

        Idempotent<PrescriptionResponse> second = service.createDraft(caller, ENCOUNTER, draftRequest(30), KEY);

        assertThat(second.replayed()).isTrue();
        ArgumentCaptor<TransactionStatus> committed = ArgumentCaptor.forClass(TransactionStatus.class);
        verify(transactionManager, atLeastOnce()).commit(committed.capture());
        assertThat(committed.getValue().isRollbackOnly()).isTrue();
        verify(prescriptionRepository, times(1)).saveAndFlush(any(Prescription.class));
    }

    @Test
    @DisplayName("A key of the wrong shape is refused with CLI_011 before anything is read")
    void malformedKeyIsRefused() {
        for (String badKey : new String[]{"", "short", "has spaces in this key!", "x".repeat(65)}) {
            assertRefused(() -> service.createDraft(caller, ENCOUNTER, draftRequest(30), badKey), "CLI_011");
            assertRefused(() -> service.replace(caller, PRESCRIPTION,
                    new ReplacePrescriptionRequest("Đổi thuốc theo diễn tiến"), badKey), "CLI_011");
        }
        verify(codeGenerator, never()).next(anyString());
    }

    // ------------------------------------------------------------------
    // Replacement with a key
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same replacement sent again returns the replacement already created")
    void retriedReplacementIsReplayed() {
        prescription("LOCKED");
        ReplacePrescriptionRequest request = new ReplacePrescriptionRequest("Đổi thuốc theo diễn tiến");
        when(codeGenerator.next("DT")).thenReturn("DT-26-0088");
        service.replace(caller, PRESCRIPTION, request, KEY);
        Prescription replacement = storedPrescription();
        when(prescriptionRepository.findByEncounter_EncounterIdAndIdempotencyKey(ENCOUNTER, KEY))
                .thenReturn(Optional.of(replacement));

        Idempotent<PrescriptionResponse> retried = service.replace(caller, PRESCRIPTION, request, KEY);

        assertThat(retried.replayed()).isTrue();
        assertThat(retried.body().prescriptionId()).isEqualTo("DT-26-0088");
        verify(prescriptionRepository, times(1)).saveAndFlush(any(Prescription.class));

        assertRefused(() -> service.replace(caller, PRESCRIPTION,
                new ReplacePrescriptionRequest("Một lý do hoàn toàn khác"), KEY), "RX_017");
    }

    @Test
    @DisplayName("A key used for a first save cannot be used for a replacement (RX_017)")
    void keyCannotCoverTwoOperations() {
        givenFirstSaveAlreadyDone();
        Prescription created = storedPrescription();
        created.setStatus("LOCKED");
        when(prescriptionRepository.findById(PRESCRIPTION)).thenReturn(Optional.of(created));
        when(prescriptionRepository.findByIdForUpdate(PRESCRIPTION)).thenReturn(Optional.of(created));

        assertRefused(() -> service.replace(caller, PRESCRIPTION,
                new ReplacePrescriptionRequest("Đổi thuốc theo diễn tiến"), KEY), "RX_017");
    }

    // ------------------------------------------------------------------
    // Cancel and lock: recognised from the state of the prescription
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Cancelling a cancelled prescription again is a replay that changes and records nothing")
    void retriedCancelIsReplayed() {
        Prescription cancelled = prescription("CANCELLED");

        Idempotent<PrescriptionResponse> retried = service.cancel(caller, PRESCRIPTION);

        assertThat(retried.replayed()).isTrue();
        assertThat(retried.body().status()).isEqualTo("CANCELLED");
        assertThat(cancelled.getUpdatedAt()).isEqualTo(SAVED_EARLIER);
        verify(prescriptionRepository, never()).saveAndFlush(any());
        verify(audit, never()).record(any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("Another doctor cannot get a replay of a cancellation")
    void cancelReplayIsOnlyForTheDoctorOfTheVisit() {
        prescription("CANCELLED");

        assertRefused(() -> service.cancel(otherDoctor, PRESCRIPTION), "CLI_004");
    }

    @Test
    @DisplayName("Locking a locked prescription again is a replay, even after the visit was signed")
    void retriedLockIsReplayed() {
        prescription("LOCKED");
        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);

        for (LockPrescriptionRequest request : new LockPrescriptionRequest[]{null, new LockPrescriptionRequest(null)}) {
            Idempotent<PrescriptionResponse> retried = service.lock(caller, PRESCRIPTION, request);
            assertThat(retried.replayed()).isTrue();
            assertThat(retried.body().status()).isEqualTo("LOCKED");
        }
        verify(prescriptionRepository, never()).saveAndFlush(any());
        verify(audit, never()).record(any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("Retried lock of a warning: the recorded justification replays, a different one is refused with RX_007")
    void retriedLockComparesTheJustificationOfAWarning() {
        prescription("LOCKED");
        givenClosingCheck(SafetyDecision.WARNING, JUSTIFICATION);

        assertThat(service.lock(caller, PRESCRIPTION, new LockPrescriptionRequest("  " + JUSTIFICATION + " "))
                .replayed()).isTrue();
        assertRefused(() -> service.lock(caller, PRESCRIPTION,
                new LockPrescriptionRequest("Một lý do khác hẳn")), "RX_007");
        verify(codeGenerator, never()).next("KTAT");
    }

    @Test
    @DisplayName("Retried lock of an ALLOW: a justification was never recorded, so sending it again still replays")
    void retriedLockIgnoresJustificationWhenTheCheckAllowed() {
        prescription("LOCKED");
        givenClosingCheck(SafetyDecision.ALLOW, null);

        assertThat(service.lock(caller, PRESCRIPTION, new LockPrescriptionRequest(JUSTIFICATION)).replayed()).isTrue();
    }

    @Test
    @DisplayName("Locking a cancelled prescription is still refused with RX_008")
    void lockingACancelledPrescriptionIsRefused() {
        prescription("CANCELLED");

        assertRefused(() -> service.lock(caller, PRESCRIPTION, null), "RX_008");
    }

    // ------------------------------------------------------------------
    // Saving a draft again
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A save with a new line sent again keeps the line it created: same id, nothing touched or audited")
    void retriedSaveKeepsTheLineItCreated() {
        Prescription draft = prescription("DRAFT");
        givenSavedLines(savedLine(draft, "CTDT-DT-26-0087-0001", amlodipine, 30),
                savedLine(draft, "CTDT-DT-26-0087-0002", paracetamol, 20));

        // line 0002 was created by the first attempt, so the retry still sends it without an id
        PrescriptionResponse saved = service.saveDraft(caller, PRESCRIPTION, request(
                line("CTDT-DT-26-0087-0001", "TH-0001", 30), line(null, "TH-0007", 20)));

        assertThat(saved.lines()).extracting(PrescriptionResponse.Line::detailId)
                .containsExactly("CTDT-DT-26-0087-0001", "CTDT-DT-26-0087-0002");
        assertThat(draft.getUpdatedAt()).isEqualTo(SAVED_EARLIER);
        verify(detailRepository, never()).saveAll(any());
        verify(detailRepository, never()).deleteAll(any(Iterable.class));
        verify(audit, never()).record(any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("A second identical line the doctor adds on purpose is still added")
    void deliberateDuplicateLineIsAdded() {
        Prescription draft = prescription("DRAFT");
        givenSavedLines(savedLine(draft, "CTDT-DT-26-0087-0001", amlodipine, 30));

        PrescriptionResponse saved = service.saveDraft(caller, PRESCRIPTION, request(
                line("CTDT-DT-26-0087-0001", "TH-0001", 30), line(null, "TH-0001", 30)));

        assertThat(saved.lines()).extracting(PrescriptionResponse.Line::detailId)
                .containsExactly("CTDT-DT-26-0087-0001", "CTDT-DT-26-0087-0002");
        assertThat(draft.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("Two identical new lines with one already saved: that one is kept and one more is added")
    void eachSavedLineIsAdoptedOnce() {
        Prescription draft = prescription("DRAFT");
        givenSavedLines(savedLine(draft, "CTDT-DT-26-0087-0001", amlodipine, 30));

        PrescriptionResponse saved = service.saveDraft(caller, PRESCRIPTION,
                request(line(null, "TH-0001", 30), line(null, "TH-0001", 30)));

        assertThat(saved.lines()).extracting(PrescriptionResponse.Line::detailId)
                .containsExactly("CTDT-DT-26-0087-0001", "CTDT-DT-26-0087-0002");
    }

    @Test
    @DisplayName("A new line that differs from the saved one replaces it, as before")
    void differentLineStillReplacesTheOldOne() {
        Prescription draft = prescription("DRAFT");
        PrescriptionDetail old = savedLine(draft, "CTDT-DT-26-0087-0001", amlodipine, 30);
        givenSavedLines(old);

        PrescriptionResponse saved = service.saveDraft(caller, PRESCRIPTION, request(line(null, "TH-0001", 60)));

        assertThat(saved.lines()).extracting(PrescriptionResponse.Line::detailId)
                .containsExactly("CTDT-DT-26-0087-0002");
        verify(detailRepository).deleteAll(List.of(old));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Medication medication(String code, String ingredient) {
        return Medication.builder().medicationId(code).medicationCode(code).commercialName(ingredient)
                .activeIngredient(ingredient).dosageStrength("500").unitOfMeasure("mg").administrationRoute("Uống")
                .dosageForm("Viên nén").isActive(true).build();
    }

    private static PrescriptionLineRequest line(String detailId, String medicationId, int quantity) {
        return new PrescriptionLineRequest(detailId, medicationId, quantity, "1 viên/lần", "Uống",
                "Sáng 1 viên sau ăn", 30);
    }

    private static SavePrescriptionRequest request(PrescriptionLineRequest... lines) {
        return new SavePrescriptionRequest("Lời dặn cũ", List.of(lines));
    }

    private static SavePrescriptionRequest draftRequest(int quantity) {
        return request(line(null, "TH-0001", quantity));
    }

    /** The prescription row the service wrote last. */
    private Prescription storedPrescription() {
        ArgumentCaptor<Prescription> stored = ArgumentCaptor.forClass(Prescription.class);
        verify(prescriptionRepository, atLeastOnce()).saveAndFlush(stored.capture());
        return stored.getValue();
    }

    /** A first save with {@link #KEY} succeeded: the prescription it wrote is now found by that key. */
    private void givenFirstSaveAlreadyDone() {
        service.createDraft(caller, ENCOUNTER, draftRequest(30), KEY);
        Prescription created = storedPrescription();
        when(prescriptionRepository.findByEncounter_EncounterIdAndIdempotencyKey(ENCOUNTER, KEY))
                .thenReturn(Optional.of(created));
    }

    /** The prescription {@link #PRESCRIPTION} exists in the given status, last saved a while ago. */
    private Prescription prescription(String status) {
        Prescription prescription = Prescription.builder().prescriptionId(PRESCRIPTION)
                .prescriptionCode(PRESCRIPTION).encounter(encounter).doctor(doctor).prescribedDateTime(SAVED_EARLIER)
                .doctorInstructions("Lời dặn cũ").status(status).createdAt(SAVED_EARLIER).updatedAt(SAVED_EARLIER)
                .build();
        when(prescriptionRepository.findById(PRESCRIPTION)).thenReturn(Optional.of(prescription));
        when(prescriptionRepository.findByIdForUpdate(PRESCRIPTION)).thenReturn(Optional.of(prescription));
        return prescription;
    }

    private PrescriptionDetail savedLine(Prescription prescription, String detailId, Medication medication,
                                         int quantity) {
        return PrescriptionDetail.builder().detailId(detailId).prescription(prescription).medication(medication)
                .quantity(quantity).dosageInstructions("1 viên/lần").administrationRoute("Uống")
                .usageFrequency("Sáng 1 viên sau ăn").durationDays(30).build();
    }

    private void givenSavedLines(PrescriptionDetail... lines) {
        when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION))).thenReturn(List.of(lines));
    }

    private void givenClosingCheck(SafetyDecision decision, String justification) {
        when(safetyCheckRepository.findLatestByPrescriptionId(PRESCRIPTION)).thenReturn(Optional.of(
                MedicationSafetyCheck.builder().checkId("KTAT-26-0001").systemDecision(decision.name())
                        .clinicalJustification(justification).evaluationDateTime(SAVED_EARLIER).build()));
    }

    private static void assertRefused(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }
}
