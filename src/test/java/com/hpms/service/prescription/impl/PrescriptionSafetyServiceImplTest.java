package com.hpms.service.prescription.impl;

import tools.jackson.databind.ObjectMapper;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.request.prescription.SafetyCheckRequest;
import com.hpms.dto.response.prescription.SafetyCheckResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.DrugInteraction;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.MedicationSafetyCheck;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.PrescriptionErrorCode;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.prescription.DrugInteractionRepository;
import com.hpms.repository.prescription.MedicationSafetyCheckRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.prescription.interaction.InteractionAnswerCache;
import com.hpms.service.prescription.interaction.impl.DrugInteractionFinderImpl;
import com.hpms.service.prescription.rxcheck.RxCheckClient;
import com.hpms.service.prescription.rxcheck.RxCheckInteractionResult;
import com.hpms.service.prescription.rxcheck.RxCheckLookup;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PrescriptionSafetyServiceImplTest {

    private static final String USER_ID = "usr_doctor";
    private static final String STAFF_ID = "NV-26-0001";
    private static final String ENCOUNTER_ID = "PK-26-0001";
    private static final String PATIENT_ID = "BN-26-0001";
    private static final String PRESCRIPTION_ID = "DT-26-0087";
    private static final Caller CALLER = new Caller(USER_ID, "DOCTOR", List.of("DEP_OUTPATIENT"));
    /** When the draft was last saved, before every test starts; the fixed clock reads a later instant. */
    private static final Instant DRAFT_SAVED_AT = Instant.parse("2026-10-15T07:55:00Z");

        @Mock
        private PrescriptionRepository prescriptionRepository;
        @Mock
        private PrescriptionDetailRepository detailRepository;
        @Mock
        private DrugAllergyHistoryRepository allergyRepository;
        @Mock
        private DrugInteractionRepository interactionRepository;
        @Mock
        private MedicationSafetyCheckRepository safetyCheckRepository;
        @Mock
        private RxCheckClient rxCheckClient;
        /** Answers nothing, so that these tests reach the internal table and RxCheck. */
        @Mock
        private InteractionAnswerCache answerCache;
        @Mock
        private EncounterAccessPolicy accessPolicy;
        @Mock
        private CodeGenerator codeGenerator;
        @Mock
        private AccountAuditRecorder audit;
        @Mock
        private PlatformTransactionManager transactionManager;

        private final Clock clock = Clock.fixed(Instant.parse("2026-10-15T08:00:00Z"), ZoneOffset.UTC);
        private final ObjectMapper objectMapper = new ObjectMapper();

        private PrescriptionSafetyServiceImpl safetyService;

        private MedicalStaff doctor;
        private Patient patient;
        private ClinicalEncounter encounter;
        private Prescription prescription;

        @BeforeEach
        void setUp() {
                when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
                safetyService = new PrescriptionSafetyServiceImpl(
                                prescriptionRepository,
                                detailRepository,
                                allergyRepository,
                                safetyCheckRepository,
                                new DrugInteractionFinderImpl(answerCache, interactionRepository, rxCheckClient,
                                                codeGenerator, transactionManager),
                                accessPolicy,
                                codeGenerator,
                                audit,
                                clock,
                                objectMapper,
                                transactionManager);

                doctor = MedicalStaff.builder().staffId(STAFF_ID).fullName("BS. Trần Minh").build();
                patient = Patient.builder().patientId(PATIENT_ID).fullName("Nguyễn Văn Bệnh").build();
                encounter = ClinicalEncounter.builder()
                                .encounterId(ENCOUNTER_ID)
                                .doctor(doctor)
                                .patient(patient)
                                .status(ClinicalConstants.PRESCRIPTION_DRAFT)
                                .build();
                prescription = Prescription.builder()
                                .prescriptionId(PRESCRIPTION_ID)
                                .encounter(encounter)
                                .doctor(doctor)
                                .status(ClinicalConstants.PRESCRIPTION_DRAFT)
                                .updatedAt(DRAFT_SAVED_AT)
                                .build();
                // Step 4 of the evaluation reloads the draft under a row lock; by default nobody edited it meanwhile.
                when(prescriptionRepository.findByIdForUpdate(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        }

        /** A copy of the draft as another request left it: same prescription, saved again at {@code savedAt}. */
        private Prescription draftSavedAgainAt(Instant savedAt) {
                return Prescription.builder()
                                .prescriptionId(PRESCRIPTION_ID)
                                .encounter(encounter)
                                .doctor(doctor)
                                .status(ClinicalConstants.PRESCRIPTION_DRAFT)
                                .updatedAt(savedAt)
                                .build();
        }

        /** The doctor owns the encounter, the draft has the given lines and the patient has no allergy. */
        private void givenDraftOfAssignedDoctor(PrescriptionDetail... lines) {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID))).thenReturn(List.of(lines));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of());
        }

        private PrescriptionDetail createLine(String detailId, String medicationId, String name,
                        String activeIngredient) {
                Medication medication = Medication.builder()
                                .medicationId(medicationId)
                                .commercialName(name)
                                .activeIngredient(activeIngredient)
                                .isActive(true)
                                .build();
                return PrescriptionDetail.builder()
                                .detailId(detailId)
                                .prescription(prescription)
                                .medication(medication)
                                .quantity(10)
                                .dosageInstructions("1 viên/lần")
                                .administrationRoute("Uống")
                                .usageFrequency("Sáng 1")
                                .durationDays(5)
                                .build();
        }

        @Test
        @DisplayName("Evaluating clean prescription: no allergy, no interaction -> ALLOW decision, canProceed is true")
        void evaluateCleanPrescription() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0001");

                PrescriptionDetail line1 = createLine("L1", "M1", "Paracetamol 500mg", "Paracetamol");
                PrescriptionDetail line2 = createLine("L2", "M2", "Amoxicillin 500mg", "Amoxicillin");
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID)))
                                .thenReturn(List.of(line1, line2));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of());
                when(interactionRepository.findByPair("Paracetamol", "Amoxicillin")).thenReturn(Optional.empty());
                when(rxCheckClient.checkInteraction("Paracetamol", "Amoxicillin")).thenReturn(RxCheckLookup.noInteraction());

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_ALLOW);
                assertThat(response.canProceed()).isTrue();
                assertThat(response.allergyCheckResult()).isEqualTo(PrescriptionConstants.RESULT_PASSED);
                assertThat(response.ddiCheckResult()).isEqualTo(PrescriptionConstants.RESULT_PASSED);
                assertThat(response.warnings()).isEmpty();

                verify(safetyCheckRepository).save(any(MedicationSafetyCheck.class));
                verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_ADD), eq(AuditConstants.ENTITY_SAFETY_CHECK),
                                eq("KQAT-26-0001"), any());
        }

        @Test
        @DisplayName("Patient has severe anaphylaxis allergy to an ingredient: BLOCK decision, canProceed is false")
        void evaluateSevereAllergyBlocks() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0002");

                PrescriptionDetail line = createLine("L1", "M1", "Amoxicillin 500mg", "Amoxicillin");
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID))).thenReturn(List.of(line));

                DrugAllergyRow allergy = new DrugAllergyRow("DU-1", "Amoxicillin", "ANAPHYLAXIS", "Phù Quinke, khó thở cấp",
                                LocalDate.now());
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of(allergy));

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_BLOCK);
                assertThat(response.canProceed()).isFalse();
                assertThat(response.allergyCheckResult()).isEqualTo(PrescriptionConstants.RESULT_CONFLICT);
                assertThat(response.allergySeverity()).isEqualTo("ANAPHYLAXIS");
                assertThat(response.allergyConflicts()).hasSize(1);
        }

        @Test
        @DisplayName("Patient has moderate allergy: WARNING decision, canProceed false without justification, true with justification")
        void evaluateModerateAllergyRequiresJustification() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0003");

                PrescriptionDetail line = createLine("L1", "M1", "Aspirin 81mg", "Aspirin");
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID))).thenReturn(List.of(line));

                DrugAllergyRow allergy = new DrugAllergyRow("DU-1", "Aspirin", "MODERATE", "Mề đay nhẹ", LocalDate.now());
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of(allergy));

                // Without justification -> canProceed = false
                SafetyCheckResponse withoutJustification = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));
                assertThat(withoutJustification.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_WARNING);
                assertThat(withoutJustification.canProceed()).isFalse();

                // With valid clinical justification -> canProceed = true
                SafetyCheckResponse withJustification = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest("Đã làm test lẩy da âm tính, dùng kèm kháng histamine"));
                assertThat(withJustification.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_WARNING);
                assertThat(withJustification.canProceed()).isTrue();
        }

        @Test
        @DisplayName("DDI found in local database cache: uses cached record and does not call external RxCheck API")
        void evaluateDdiFromDatabaseCache() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0004");

                PrescriptionDetail line1 = createLine("L1", "M1", "Warfarin 5mg", "Warfarin");
                PrescriptionDetail line2 = createLine("L2", "M2", "Aspirin 100mg", "Aspirin");
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID)))
                                .thenReturn(List.of(line1, line2));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of());

                DrugInteraction cached = DrugInteraction.builder()
                                .interactionId("TT-0001")
                                .ingredientA("Warfarin")
                                .ingredientB("Aspirin")
                                .severity("SEVERE")
                                .description("Nguy cơ xuất huyết cao")
                                .build();
                when(interactionRepository.findByPair("Warfarin", "Aspirin")).thenReturn(Optional.of(cached));

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_BLOCK);
                assertThat(response.canProceed()).isFalse();
                assertThat(response.ddiCheckResult()).isEqualTo(PrescriptionConstants.RESULT_CONFLICT);
                assertThat(response.ddiConflicts()).hasSize(1);
                assertThat(response.ddiConflicts().get(0).source()).isEqualTo("internal / cache");

                verify(rxCheckClient, never()).checkInteraction(any(), any());
        }

        @Test
        @DisplayName("DDI cache miss: calls external RxCheck, caches result in DB, returns conflict")
        void evaluateDdiCacheMissCallsRxCheckAndAccumulates() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0005");
                when(codeGenerator.next(PrescriptionConstants.INTERACTION_CODE_PREFIX)).thenReturn("TT-26-0099");

                PrescriptionDetail line1 = createLine("L1", "M1", "Metformin 500mg", "Metformin");
                PrescriptionDetail line2 = createLine("L2", "M2", "Ciprofloxacin 500mg", "Ciprofloxacin");
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID)))
                                .thenReturn(List.of(line1, line2));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of());
                when(interactionRepository.findByPair("Metformin", "Ciprofloxacin")).thenReturn(Optional.empty());

                RxCheckInteractionResult rxResult = new RxCheckInteractionResult(
                                true, "moderate", 2, "Altered glycemic control",
                                "May increase hypoglycemia risk", "Monitor blood glucose closely", List.of("DDInter"));
                when(rxCheckClient.checkInteraction("Metformin", "Ciprofloxacin"))
                                .thenReturn(RxCheckLookup.interactionFound(rxResult));

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_WARNING);
                assertThat(response.ddiConflicts()).hasSize(1);
                assertThat(response.ddiConflicts().get(0).source()).isEqualTo("rxcheck / external");

                // Verify accumulated into database
                ArgumentCaptor<DrugInteraction> savedInteraction = ArgumentCaptor.forClass(DrugInteraction.class);
                verify(interactionRepository).saveAndFlush(savedInteraction.capture());
                assertThat(savedInteraction.getValue().getInteractionId()).isEqualTo("TT-26-0099");
                assertThat(savedInteraction.getValue().getIngredientA()).isEqualTo("Metformin");
                assertThat(savedInteraction.getValue().getIngredientB()).isEqualTo("Ciprofloxacin");
                assertThat(savedInteraction.getValue().getSeverity()).isEqualTo("MODERATE");
        }

        @Test
        @DisplayName("Prescription has no medication lines: throws EMPTY_PRESCRIPTION error")
        void evaluateEmptyLinesThrows() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID))).thenReturn(List.of());

        assertThatThrownBy(() -> safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null)))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo(PrescriptionErrorCode.EMPTY_PRESCRIPTION.code()));
    }

        @Test
        @DisplayName("Prescription is locked: throws PRESCRIPTION_LOCKED error")
        void evaluateLockedThrows() {
                prescription.setStatus(ClinicalConstants.PRESCRIPTION_LOCKED);
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);

        assertThatThrownBy(() -> safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null)))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo(PrescriptionErrorCode.PRESCRIPTION_LOCKED.code()));
    }

        @Test
        @DisplayName("Doctor is not assigned to the encounter: throws DOCTOR_NOT_ASSIGNED error")
        void evaluateUnauthorizedDoctorThrows() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(false);

        assertThatThrownBy(() -> safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null)))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED.code()));
    }

        @Test
        @DisplayName("Reading latest safety check: returns snapshot or throws SAFETY_CHECK_NOT_FOUND")
        void getLatestSnapshot() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);

                MedicationSafetyCheck snapshot = MedicationSafetyCheck.builder()
                                .checkId("KQAT-26-0001")
                                .prescription(prescription)
                                .doctor(doctor)
                                .evaluationDateTime(Instant.now())
                                .systemDecision("ALLOW")
                                .allergyCheckResult("PASSED")
                                .allergySeverity(null)
                                .ddiCheckResult("PASSED")
                                .ddiSeverity(null)
                                .warningListJson("[]")
                                .build();
                when(safetyCheckRepository.findLatestByPrescriptionId(PRESCRIPTION_ID))
                                .thenReturn(Optional.of(snapshot));

                SafetyCheckResponse response = safetyService.getLatest(CALLER, PRESCRIPTION_ID);
                assertThat(response.checkId()).isEqualTo("KQAT-26-0001");
                assertThat(response.systemDecision()).isEqualTo("ALLOW");
                assertThat(response.canProceed()).isTrue();

        when(safetyCheckRepository.findLatestByPrescriptionId(PRESCRIPTION_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> safetyService.getLatest(CALLER, PRESCRIPTION_ID))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo(PrescriptionErrorCode.SAFETY_CHECK_NOT_FOUND.code()));
    }

        @Test
        @DisplayName("Patient has MILD allergy: WARNING decision, requires justification >= 5 chars to proceed")
        void evaluateMildAllergyRequiresJustification() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0006");

                PrescriptionDetail line = createLine("L1", "M1", "Paracetamol 500mg", "Paracetamol");
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID))).thenReturn(List.of(line));

                DrugAllergyRow mildAllergy = new DrugAllergyRow("DU-1", "Paracetamol", "MILD", "Ngứa nhẹ", LocalDate.now());
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of(mildAllergy));

                SafetyCheckResponse withoutJustification = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));
                assertThat(withoutJustification.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_WARNING);
                assertThat(withoutJustification.canProceed()).isFalse();

                SafetyCheckResponse withJustification = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest("Bệnh nhân chỉ ngứa nhẹ trước đây, cần hạ sốt"));
                assertThat(withJustification.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_WARNING);
                assertThat(withJustification.canProceed()).isTrue();
        }

        @Test
        @DisplayName("Cache persistence race failure does not abort saving the medication safety check snapshot")
        void cacheFailureDoesNotAbortSafetyCheck() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0007");
                when(codeGenerator.next(PrescriptionConstants.INTERACTION_CODE_PREFIX)).thenReturn("TT-26-0100");

                PrescriptionDetail line1 = createLine("L1", "M1", "Metformin 500mg", "Metformin");
                PrescriptionDetail line2 = createLine("L2", "M2", "Ciprofloxacin 500mg", "Ciprofloxacin");
                when(detailRepository.findByPrescriptionIds(List.of(PRESCRIPTION_ID)))
                                .thenReturn(List.of(line1, line2));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of());
                when(interactionRepository.findByPair("Metformin", "Ciprofloxacin")).thenReturn(Optional.empty());
                when(rxCheckClient.checkInteraction("Metformin", "Ciprofloxacin")).thenReturn(RxCheckLookup.interactionFound(
                                new RxCheckInteractionResult(true, "moderate", 2, "M", "S", "G", List.of())));
                when(interactionRepository.saveAndFlush(any(DrugInteraction.class)))
                                .thenThrow(new DataIntegrityViolationException("duplicate key"));

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.checkId()).isEqualTo("KQAT-26-0007");
                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_WARNING);
                verify(safetyCheckRepository).save(any(MedicationSafetyCheck.class));
        }

        @Test
        @DisplayName("Refusals during safety evaluation are recorded in the audit log")
        void evaluateRefusalIsAudited() {
                prescription.setStatus(ClinicalConstants.PRESCRIPTION_LOCKED);
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);

                assertThatThrownBy(() -> safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null)))
                                .isInstanceOf(AppException.class);

                verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                                eq(AuditConstants.ENTITY_SAFETY_CHECK), eq(PRESCRIPTION_ID), any());
        }

        @Test
        @DisplayName("Penicillin allergy and a penicillamine prescription: no allergy conflict, ALLOW")
        void allergenMatchUsesWholeWords() {
                givenDraftOfAssignedDoctor(createLine("L1", "M1", "Cuprimine 250mg", "Penicillamine"));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of(
                                new DrugAllergyRow("DU-1", "Penicillin", "SEVERE", "Sốc phản vệ", LocalDate.of(2024, 5, 2))));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0040");

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.allergyConflicts()).isEmpty();
                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_ALLOW);
        }

        @Test
        @DisplayName("Amoxicillin allergy and an amoxicillin trihydrate prescription: SEVERE conflict, BLOCK")
        void allergenMatchesIngredientWithSalt() {
                givenDraftOfAssignedDoctor(createLine("L1", "M1", "Amoxicillin 500mg", "Amoxicillin trihydrate"));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of(
                                new DrugAllergyRow("DU-1", "Amoxicillin", "SEVERE", "Phù mạch", LocalDate.of(2024, 5, 2))));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0041");

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.allergyConflicts()).singleElement()
                                .extracting(SafetyCheckResponse.AllergyConflictItem::activeIngredient)
                                .isEqualTo("Amoxicillin trihydrate");
                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_BLOCK);
        }

        // ------------------------------------------------------------------
        // Interaction pairs RxCheck could not verify
        // ------------------------------------------------------------------

        @Test
        @DisplayName("RxCheck unavailable for a pair: ALLOW stays, but DDI result is UNVERIFIED with an INFO card")
        void unavailableRxCheckIsReportedAsUnverified() {
                givenDraftOfAssignedDoctor(
                                createLine("L1", "M1", "Metformin 500mg", "Metformin"),
                                createLine("L2", "M2", "Ciprofloxacin 500mg", "Ciprofloxacin"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0030");
                when(interactionRepository.findByPair("Metformin", "Ciprofloxacin")).thenReturn(Optional.empty());
                when(rxCheckClient.checkInteraction("Metformin", "Ciprofloxacin")).thenReturn(RxCheckLookup.unavailable());

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_ALLOW);
                assertThat(response.canProceed()).isTrue();
                assertThat(response.ddiCheckResult()).isEqualTo(PrescriptionConstants.RESULT_UNVERIFIED);
                assertThat(response.ddiConflicts()).isEmpty();
                assertThat(response.warnings()).singleElement().satisfies(card -> {
                        assertThat(card.warningType()).isEqualTo(PrescriptionConstants.WARNING_TYPE_INTERACTION_UNVERIFIED);
                        assertThat(card.severity()).isEqualTo(PrescriptionConstants.WARNING_SEVERITY_INFO);
                        assertThat(card.title()).contains("Metformin").contains("Ciprofloxacin");
                });
                // Nothing was learned, so nothing is cached: the next check asks RxCheck again.
                verify(interactionRepository, never()).saveAndFlush(any(DrugInteraction.class));
        }

        @Test
        @DisplayName("Client returning null for a pair: treated as unverified, never as a verified pass")
        void nullLookupIsTreatedAsUnverified() {
                givenDraftOfAssignedDoctor(
                                createLine("L1", "M1", "Metformin 500mg", "Metformin"),
                                createLine("L2", "M2", "Ciprofloxacin 500mg", "Ciprofloxacin"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0031");
                when(interactionRepository.findByPair("Metformin", "Ciprofloxacin")).thenReturn(Optional.empty());
                when(rxCheckClient.checkInteraction("Metformin", "Ciprofloxacin")).thenReturn(null);

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.ddiCheckResult()).isEqualTo(PrescriptionConstants.RESULT_UNVERIFIED);
        }

        @Test
        @DisplayName("One cached conflict and one unverified pair: DDI result is CONFLICT and both cards are shown")
        void conflictOutranksUnverifiedPair() {
                givenDraftOfAssignedDoctor(
                                createLine("L1", "M1", "Warfarin 5mg", "Warfarin"),
                                createLine("L2", "M2", "Aspirin 100mg", "Aspirin"),
                                createLine("L3", "M3", "Omeprazole 20mg", "Omeprazole"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0032");
                when(interactionRepository.findByPair("Warfarin", "Aspirin")).thenReturn(Optional.of(
                                DrugInteraction.builder().interactionId("TT-0001").ingredientA("Warfarin")
                                                .ingredientB("Aspirin").severity("MODERATE")
                                                .description("Tăng nguy cơ chảy máu").build()));
                when(interactionRepository.findByPair("Warfarin", "Omeprazole")).thenReturn(Optional.empty());
                when(interactionRepository.findByPair("Aspirin", "Omeprazole")).thenReturn(Optional.empty());
                when(rxCheckClient.checkInteraction("Warfarin", "Omeprazole")).thenReturn(RxCheckLookup.unavailable());
                when(rxCheckClient.checkInteraction("Aspirin", "Omeprazole")).thenReturn(RxCheckLookup.noInteraction());

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_WARNING);
                assertThat(response.ddiCheckResult()).isEqualTo(PrescriptionConstants.RESULT_CONFLICT);
                assertThat(response.warnings()).extracting(SafetyCheckResponse.SafetyWarningItem::warningType)
                                .containsExactly(PrescriptionConstants.WARNING_TYPE_INTERACTION,
                                                PrescriptionConstants.WARNING_TYPE_INTERACTION_UNVERIFIED);
        }

        @Test
        @DisplayName("Unverified pair read back by getLatest(): the INFO card stays, it is not an interaction conflict")
        void getLatestKeepsUnverifiedCardOutOfConflicts() {
                givenDraftOfAssignedDoctor(
                                createLine("L1", "M1", "Metformin 500mg", "Metformin"),
                                createLine("L2", "M2", "Ciprofloxacin 500mg", "Ciprofloxacin"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0033");
                when(interactionRepository.findByPair("Metformin", "Ciprofloxacin")).thenReturn(Optional.empty());
                when(rxCheckClient.checkInteraction("Metformin", "Ciprofloxacin")).thenReturn(RxCheckLookup.unavailable());
                safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null));
                ArgumentCaptor<MedicationSafetyCheck> recorded = ArgumentCaptor.forClass(MedicationSafetyCheck.class);
                verify(safetyCheckRepository).save(recorded.capture());
                when(safetyCheckRepository.findLatestByPrescriptionId(PRESCRIPTION_ID))
                                .thenReturn(Optional.of(recorded.getValue()));

                SafetyCheckResponse readBack = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(readBack.ddiCheckResult()).isEqualTo(PrescriptionConstants.RESULT_UNVERIFIED);
                assertThat(readBack.warnings()).singleElement().extracting(SafetyCheckResponse.SafetyWarningItem::warningType)
                                .isEqualTo(PrescriptionConstants.WARNING_TYPE_INTERACTION_UNVERIFIED);
                assertThat(readBack.ddiConflicts()).isEmpty();
        }

        // ------------------------------------------------------------------
        // Reading the latest check back
        // ------------------------------------------------------------------

        /** The doctor owns the encounter and the latest check of the prescription is {@code snapshot}. */
        private void givenLatestCheck(MedicationSafetyCheck snapshot) {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(true);
                when(safetyCheckRepository.findLatestByPrescriptionId(PRESCRIPTION_ID)).thenReturn(Optional.of(snapshot));
        }

        private MedicationSafetyCheck snapshotEvaluatedAt(Instant evaluatedAt, String decision, String justification,
                        String warningListJson) {
                return MedicationSafetyCheck.builder()
                                .checkId("KQAT-26-0020")
                                .prescription(prescription)
                                .doctor(doctor)
                                .evaluationDateTime(evaluatedAt)
                                .systemDecision(decision)
                                .clinicalJustification(justification)
                                .allergyCheckResult(PrescriptionConstants.RESULT_PASSED)
                                .ddiCheckResult(PrescriptionConstants.RESULT_PASSED)
                                .warningListJson(warningListJson)
                                .build();
        }

        @Test
        @DisplayName("Latest ALLOW check older than the last draft save: stale, canProceed false")
        void getLatestReportsStaleCheck() {
                givenLatestCheck(snapshotEvaluatedAt(DRAFT_SAVED_AT.minusSeconds(60),
                                PrescriptionConstants.DECISION_ALLOW, null, "[]"));

                SafetyCheckResponse response = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(response.stale()).isTrue();
                assertThat(response.canProceed()).isFalse();
                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_ALLOW);
        }

        @Test
        @DisplayName("Latest check run exactly when the draft was saved, or later: not stale, canProceed true")
        void getLatestFreshCheckAtBoundary() {
                givenLatestCheck(snapshotEvaluatedAt(DRAFT_SAVED_AT, PrescriptionConstants.DECISION_ALLOW, null, "[]"));

                SafetyCheckResponse response = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(response.stale()).isFalse();
                assertThat(response.canProceed()).isTrue();
        }

        @Test
        @DisplayName("Justified WARNING check that went stale: canProceed false even with the justification")
        void getLatestStaleWarningCannotProceed() {
                givenLatestCheck(snapshotEvaluatedAt(DRAFT_SAVED_AT.minusSeconds(1),
                                PrescriptionConstants.DECISION_WARNING, "Đã cân nhắc lợi ích điều trị", "[]"));

                SafetyCheckResponse response = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(response.stale()).isTrue();
                assertThat(response.canProceed()).isFalse();
        }

        @Test
        @DisplayName("Locked prescription: its closing check is never reported stale, although locking moved updated_at")
        void getLatestOfLockedPrescriptionIsNotStale() {
                prescription.setStatus(ClinicalConstants.PRESCRIPTION_LOCKED);
                givenLatestCheck(snapshotEvaluatedAt(DRAFT_SAVED_AT.minusSeconds(60),
                                PrescriptionConstants.DECISION_ALLOW, null, "[]"));

                SafetyCheckResponse response = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(response.stale()).isFalse();
        }

        @Test
        @DisplayName("WARNING check whose justification is only blanks: canProceed false")
        void getLatestBlankJustificationCannotProceed() {
                givenLatestCheck(snapshotEvaluatedAt(DRAFT_SAVED_AT.plusSeconds(1),
                                PrescriptionConstants.DECISION_WARNING, "        ", "[]"));

                assertThat(safetyService.getLatest(CALLER, PRESCRIPTION_ID).canProceed()).isFalse();
        }

        @Test
        @DisplayName("Allergy and interaction conflicts returned by evaluate() are read back the same by getLatest()")
        void getLatestRebuildsConflictsRecordedByEvaluate() {
                givenDraftOfAssignedDoctor(
                                createLine("L1", "M1", "Warfarin 5mg", "Warfarin"),
                                createLine("L2", "M2", "Aspirin 100mg", "Aspirin"));
                when(allergyRepository.findActiveByPatientId(PATIENT_ID)).thenReturn(List.of(
                                new DrugAllergyRow("DU-1", "Aspirin", "MILD", "Mề đay", LocalDate.of(2025, 3, 1))));
                when(interactionRepository.findByPair("Warfarin", "Aspirin")).thenReturn(Optional.of(
                                DrugInteraction.builder().interactionId("TT-0001").ingredientA("Warfarin")
                                                .ingredientB("Aspirin").severity("MODERATE")
                                                .description("Tăng nguy cơ chảy máu").build()));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0021");

                SafetyCheckResponse evaluated = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));
                ArgumentCaptor<MedicationSafetyCheck> recorded = ArgumentCaptor.forClass(MedicationSafetyCheck.class);
                verify(safetyCheckRepository).save(recorded.capture());
                when(safetyCheckRepository.findLatestByPrescriptionId(PRESCRIPTION_ID))
                                .thenReturn(Optional.of(recorded.getValue()));

                SafetyCheckResponse readBack = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(readBack.allergyConflicts()).isEqualTo(evaluated.allergyConflicts()).hasSize(1);
                assertThat(readBack.ddiConflicts()).isEqualTo(evaluated.ddiConflicts()).hasSize(1);
                assertThat(readBack.warnings()).isEqualTo(evaluated.warnings()).hasSize(2);
                assertThat(readBack.ddiConflicts().get(0).source()).isEqualTo("internal / cache");
        }

        @Test
        @DisplayName("Snapshot written before conflicts were stored: warnings still read, no structured conflicts")
        void getLatestReadsLegacyWarningJson() {
                givenLatestCheck(snapshotEvaluatedAt(DRAFT_SAVED_AT, PrescriptionConstants.DECISION_WARNING,
                                "Đã cân nhắc lợi ích điều trị", """
                                [{"warningType":"ALLERGY","severity":"MILD","title":"Dị ứng hoạt chất: Aspirin",
                                  "message":"Bệnh nhân có tiền sử dị ứng"},
                                 {"warningType":"INTERACTION","severity":"MODERATE","title":"Tương tác",
                                  "message":"Tăng nguy cơ chảy máu"}]
                                """));

                SafetyCheckResponse response = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(response.warnings()).hasSize(2);
                assertThat(response.warnings().get(0).title()).isEqualTo("Dị ứng hoạt chất: Aspirin");
                assertThat(response.allergyConflicts()).isEmpty();
                assertThat(response.ddiConflicts()).isEmpty();
                assertThat(response.canProceed()).isTrue();
        }

        @Test
        @DisplayName("Unreadable warning JSON in a snapshot: no warnings rather than a failed read")
        void getLatestToleratesCorruptWarningJson() {
                givenLatestCheck(snapshotEvaluatedAt(DRAFT_SAVED_AT, PrescriptionConstants.DECISION_ALLOW, null,
                                "{not json"));

                SafetyCheckResponse response = safetyService.getLatest(CALLER, PRESCRIPTION_ID);

                assertThat(response.warnings()).isEmpty();
                assertThat(response.allergyConflicts()).isEmpty();
        }

        @Test
        @DisplayName("Reading the latest check of someone else's encounter: DOCTOR_NOT_ASSIGNED")
        void getLatestRefusesOtherDoctor() {
                when(accessPolicy.staffIdOf(USER_ID)).thenReturn(Optional.of(STAFF_ID));
                when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
                when(accessPolicy.isDoctorOfEncounter(STAFF_ID, encounter)).thenReturn(false);

                assertThatThrownBy(() -> safetyService.getLatest(CALLER, PRESCRIPTION_ID))
                                .isInstanceOf(AppException.class)
                                .satisfies(ex -> assertThat(((AppException) ex).getCode())
                                                .isEqualTo(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED.code()));
        }

        // ------------------------------------------------------------------
        // Draft edited while the evaluation is running
        // ------------------------------------------------------------------

        @Test
        @DisplayName("Draft saved again while RxCheck was being called: result is discarded with RX_016 and never recorded")
        void draftEditedDuringEvaluationIsRefused() {
                givenDraftOfAssignedDoctor(
                                createLine("L1", "M1", "Metformin 500mg", "Metformin"),
                                createLine("L2", "M2", "Ciprofloxacin 500mg", "Ciprofloxacin"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0010");
                when(interactionRepository.findByPair("Metformin", "Ciprofloxacin")).thenReturn(Optional.empty());
                // The doctor saves the draft (for example adding a dangerous drug) while RxCheck is answering.
                when(rxCheckClient.checkInteraction("Metformin", "Ciprofloxacin")).thenAnswer(call -> {
                        when(prescriptionRepository.findByIdForUpdate(PRESCRIPTION_ID))
                                        .thenReturn(Optional.of(draftSavedAgainAt(DRAFT_SAVED_AT.plusSeconds(30))));
                        return RxCheckLookup.noInteraction();
                });

                assertThatThrownBy(() -> safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null)))
                                .isInstanceOf(AppException.class)
                                .satisfies(ex -> assertThat(((AppException) ex).getCode())
                                                .isEqualTo(PrescriptionErrorCode.SAFETY_CHECK_OUTDATED.code()));

                verify(safetyCheckRepository, never()).save(any(MedicationSafetyCheck.class));
                verify(audit, never()).record(any(), any(), any(), any(), any());
                verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                                eq(AuditConstants.ENTITY_SAFETY_CHECK), eq(PRESCRIPTION_ID), any());
        }

        @Test
        @DisplayName("Draft unchanged during the evaluation: the result is recorded after re-reading the row under a lock")
        void unchangedDraftIsRecordedUnderRowLock() {
                givenDraftOfAssignedDoctor(createLine("L1", "M1", "Paracetamol 500mg", "Paracetamol"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0011");
                // A different instance with the same version: what a fresh read in the write transaction returns.
                when(prescriptionRepository.findByIdForUpdate(PRESCRIPTION_ID))
                                .thenReturn(Optional.of(draftSavedAgainAt(DRAFT_SAVED_AT)));

                SafetyCheckResponse response = safetyService.evaluate(CALLER, PRESCRIPTION_ID,
                                new SafetyCheckRequest(null));

                assertThat(response.systemDecision()).isEqualTo(PrescriptionConstants.DECISION_ALLOW);
                verify(prescriptionRepository).findByIdForUpdate(PRESCRIPTION_ID);
                ArgumentCaptor<MedicationSafetyCheck> recorded = ArgumentCaptor.forClass(MedicationSafetyCheck.class);
                verify(safetyCheckRepository).save(recorded.capture());
                assertThat(recorded.getValue().getEvaluationDateTime()).isAfterOrEqualTo(DRAFT_SAVED_AT);
        }

        @Test
        @DisplayName("Draft locked by another request during the evaluation: refused with RX_007, nothing recorded")
        void draftLockedDuringEvaluationIsRefused() {
                givenDraftOfAssignedDoctor(createLine("L1", "M1", "Paracetamol 500mg", "Paracetamol"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0012");
                Prescription lockedMeanwhile = draftSavedAgainAt(DRAFT_SAVED_AT);
                lockedMeanwhile.setStatus(ClinicalConstants.PRESCRIPTION_LOCKED);
                when(prescriptionRepository.findByIdForUpdate(PRESCRIPTION_ID)).thenReturn(Optional.of(lockedMeanwhile));

                assertThatThrownBy(() -> safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null)))
                                .isInstanceOf(AppException.class)
                                .satisfies(ex -> assertThat(((AppException) ex).getCode())
                                                .isEqualTo(PrescriptionErrorCode.PRESCRIPTION_LOCKED.code()));
                verify(safetyCheckRepository, never()).save(any(MedicationSafetyCheck.class));
        }

        @Test
        @DisplayName("Prescription deleted during the evaluation: refused with RX_001, nothing recorded")
        void prescriptionGoneDuringEvaluationIsRefused() {
                givenDraftOfAssignedDoctor(createLine("L1", "M1", "Paracetamol 500mg", "Paracetamol"));
                when(codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX)).thenReturn("KQAT-26-0013");
                when(prescriptionRepository.findByIdForUpdate(PRESCRIPTION_ID)).thenReturn(Optional.empty());

                assertThatThrownBy(() -> safetyService.evaluate(CALLER, PRESCRIPTION_ID, new SafetyCheckRequest(null)))
                                .isInstanceOf(AppException.class)
                                .satisfies(ex -> assertThat(((AppException) ex).getCode())
                                                .isEqualTo(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND.code()));
                verify(safetyCheckRepository, never()).save(any(MedicationSafetyCheck.class));
        }
}
