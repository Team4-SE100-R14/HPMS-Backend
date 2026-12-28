package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.encounter.SaveExaminationRequest;
import com.hpms.dto.response.encounter.ExaminationResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.EncounterDiagnosis;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.EncounterDiagnosisStage;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.EncounterDiagnosisRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterExaminationService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Clinical examination documentation service (UC-EXAM-02 - Medical Notes & Diagnoses):
 * <ul>
 *   <li><b>Read Examination Notes</b>: Powers the clinical consultation screen, projecting patient demographic data,
 *       chief complaint, clinical symptoms, preliminary ICD-10 diagnosis, and final ICD-10 diagnosis.</li>
 *   <li><b>Save Examination Notes</b>: Handles both periodic background auto-saves and manual saves by the doctor.
 *       Acquires a pessimistic row lock ({@code findByIdForUpdate}) inside the transaction to avoid state conflicts
 *       with concurrent clinical sign-offs ({@code EncounterSignOffService}).</li>
 *   <li><b>Access Control & State Invariants</b>: Only the examining doctor assigned to the encounter may modify the
 *       draft, and only while the encounter is in {@code IN_PROGRESS} status and unlocked.</li>
 *   <li><b>Audit Trail (HIPAA/PHI)</b>: To protect patient health information, only text field lengths and ICD-10 codes
 *       are recorded in the audit trail, never sensitive raw clinical narratives.</li>
 * </ul>
 */
@Service
public class EncounterExaminationServiceImpl implements EncounterExaminationService {

    private static final Logger log = LoggerFactory.getLogger(EncounterExaminationServiceImpl.class);
    private static final String CARD_EXAMINATION = "examination";

    private final ClinicalEncounterRepository encounterRepository;
    private final EncounterDiagnosisRepository encounterDiagnosisRepository;
    private final Icd10DiagnosisRepository icd10Repository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final PiiProtector protector;
    private final Clock clock;
    private final TransactionTemplate transaction;

    @Autowired
    public EncounterExaminationServiceImpl(ClinicalEncounterRepository encounterRepository,
                                           EncounterDiagnosisRepository encounterDiagnosisRepository,
                                           Icd10DiagnosisRepository icd10Repository,
                                           EncounterAccessPolicy accessPolicy,
                                           AccountAuditRecorder audit,
                                           PiiProtector protector,
                                           Clock clock,
                                           PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.encounterDiagnosisRepository = encounterDiagnosisRepository;
        this.icd10Repository = icd10Repository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.protector = protector;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------
    // Reading examination notes
    // ------------------------------------------------------------------

    /**
     * Reads the examination details for the consultation screen:
     * - Verifies read permissions for the examining doctor.
     * - Records an audit event for medical record access within the transaction.
     */
    @Override
    public ExaminationResponse read(Caller caller, String encounterId) {
        try {
            String staffId = staffIdOf(caller);
            return transaction.execute(status -> readInTransaction(caller, encounterId, staffId));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_VIEW, encounterId, refusal);
            throw refusal;
        }
    }

    private ExaminationResponse readInTransaction(Caller caller, String encounterId, String staffId) {
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        if (!accessPolicy.mayReadExamination(staffId, encounter)
                && !accessPolicy.mayReadSignedExamination(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }

        LocalDate hospitalToday = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        boolean editable = accessPolicy.mayWriteExamination(staffId, encounter);
        ExaminationResponse response = toExaminationResponse(encounter, editable, hospitalToday, null);

        // Audit log access to the clinical examination card
        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object().put("card", CARD_EXAMINATION).build());
        return response;
    }

    // ------------------------------------------------------------------
    // Saving examination notes
    // ------------------------------------------------------------------

    /**
     * Saves or patches clinical examination fields (chief complaint, symptoms, ICD-10 diagnoses):
     * - Resolves and validates ICD-10 codes against the catalog prior to acquiring a database lock.
     * - Updates fields and logs non-PHI audit changes.
     */
    @Override
    public ExaminationResponse save(Caller caller, String encounterId, SaveExaminationRequest request) {
        String staffId = staffIdOf(caller);
        ExaminationDraftCommand draftCommand = ExaminationDraftCommand.from(request);
        Icd10Diagnosis preliminary = resolveCode(draftCommand.preliminaryCode());
        Icd10Diagnosis finalDiagnosis = resolveCode(draftCommand.finalCode());
        List<Icd10Diagnosis> secondaryPreliminary = resolveCodes(draftCommand.secondaryPreliminaryCodes());
        List<Icd10Diagnosis> secondaryFinal = resolveCodes(draftCommand.secondaryFinalCodes());
        try {
            return transaction.execute(status -> saveInTransaction(caller, encounterId, staffId, draftCommand,
                    preliminary, finalDiagnosis, secondaryPreliminary, secondaryFinal));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_UPDATE, encounterId, refusal);
            throw refusal;
        }
    }

    private ExaminationResponse saveInTransaction(Caller caller, String encounterId, String staffId,
                                                  ExaminationDraftCommand draftCommand,
                                                  Icd10Diagnosis preliminary, Icd10Diagnosis finalDiagnosis,
                                                  List<Icd10Diagnosis> secondaryPreliminary,
                                                  List<Icd10Diagnosis> secondaryFinal) {
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        validateCanWriteExamination(staffId, encounter);

        List<EncounterDiagnosis> existingDiagnoses =
                encounterDiagnosisRepository.findByEncounterIdWithDiagnosis(encounterId);

        AuditJson changes = AuditJson.object();
        boolean changed = false;
        if (draftCommand.chiefComplaint() != null
                && !draftCommand.chiefComplaint().equals(encounter.getChiefComplaint())) {
            changes.change("chiefComplaintLength", String.valueOf(lengthOf(encounter.getChiefComplaint())),
                    String.valueOf(draftCommand.chiefComplaint().length()));
            encounter.setChiefComplaint(draftCommand.chiefComplaint());
            changed = true;
        }
        if (draftCommand.symptoms() != null
                && !Objects.equals(draftCommand.symptomsOrNull(), encounter.getClinicalSymptoms())) {
            changes.change("clinicalSymptomsLength", String.valueOf(lengthOf(encounter.getClinicalSymptoms())),
                    String.valueOf(lengthOf(draftCommand.symptomsOrNull())));
            encounter.setClinicalSymptoms(draftCommand.symptomsOrNull());
            changed = true;
        }

        boolean preliminaryPrimaryChanged = false;
        if (draftCommand.preliminaryCode() != null
                && !Objects.equals(codeOf(preliminary), codeOf(encounter.getPreliminaryDiagnosis()))) {
            changes.change("preliminaryIcd10Code", orEmpty(codeOf(encounter.getPreliminaryDiagnosis())),
                    orEmpty(codeOf(preliminary)));
            encounter.setPreliminaryDiagnosis(preliminary == null ? null
                    : icd10Repository.getReferenceById(preliminary.getIcd10Code()));
            preliminaryPrimaryChanged = true;
            changed = true;
        }
        boolean finalPrimaryChanged = false;
        if (draftCommand.finalCode() != null
                && !Objects.equals(codeOf(finalDiagnosis), codeOf(encounter.getFinalDiagnosis()))) {
            changes.change("finalIcd10Code", orEmpty(codeOf(encounter.getFinalDiagnosis())),
                    orEmpty(codeOf(finalDiagnosis)));
            encounter.setFinalDiagnosis(finalDiagnosis == null ? null
                    : icd10Repository.getReferenceById(finalDiagnosis.getIcd10Code()));
            finalPrimaryChanged = true;
            changed = true;
        }

        if (preliminaryPrimaryChanged || draftCommand.secondaryPreliminaryCodes() != null) {
            boolean stageChanged = syncDiagnosisStage(
                    encounterId,
                    EncounterDiagnosisStage.PRELIMINARY,
                    codeOf(encounter.getPreliminaryDiagnosis()),
                    draftCommand.preliminaryCode() != null,
                    secondaryPreliminary,
                    existingDiagnoses,
                    "secondaryPreliminaryIcd10Codes",
                    changes);
            changed = changed || stageChanged;
        }

        if (finalPrimaryChanged || draftCommand.secondaryFinalCodes() != null) {
            boolean stageChanged = syncDiagnosisStage(
                    encounterId,
                    EncounterDiagnosisStage.FINAL,
                    codeOf(encounter.getFinalDiagnosis()),
                    draftCommand.finalCode() != null,
                    secondaryFinal,
                    existingDiagnoses,
                    "secondaryFinalIcd10Codes",
                    changes);
            changed = changed || stageChanged;
        }

        if (changed) {
            // Joins this transaction: changes and audit log persist atomically together
            audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                    changes.build());
        }

        LocalDate hospitalToday = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        boolean editable = accessPolicy.mayWriteExamination(staffId, encounter);
        return toExaminationResponse(encounter, editable, hospitalToday, clock.instant());
    }

    /**
     * Synchronizes {@code encounter_diagnosis} rows for one stage (PRELIMINARY or FINAL).
     * Returns {@code true} if the secondary code list changed (primary change is tracked by the caller).
     */
    private boolean syncDiagnosisStage(String encounterId,
                                       EncounterDiagnosisStage stage,
                                       String effectivePrimaryCode,
                                       boolean primaryWasSent,
                                       List<Icd10Diagnosis> requestedSecondaries,
                                       List<EncounterDiagnosis> existingAll,
                                       String auditFieldName,
                                       AuditJson changes) {
        List<String> previousSecondaryCodes = existingAll.stream()
                .filter(d -> stage.name().equals(d.getDiagnosisStage()) && !Boolean.TRUE.equals(d.getIsPrimary()))
                .map(EncounterDiagnosis::getIcd10Code)
                .toList();

        List<String> nextSecondaryCodes;
        if (requestedSecondaries != null) {
            // Secondary list was explicitly sent: deduplicate against effective primary
            nextSecondaryCodes = requestedSecondaries.stream()
                    .map(Icd10Diagnosis::getIcd10Code)
                    .filter(code -> !code.equals(effectivePrimaryCode))
                    .toList();
            if (effectivePrimaryCode == null && !nextSecondaryCodes.isEmpty()) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Cần chọn chẩn đoán chính trước khi thêm chẩn đoán kèm theo");
            }
        } else if (primaryWasSent && effectivePrimaryCode == null) {
            // Primary was explicitly cleared without specifying secondaries -> clear stage cleanly
            nextSecondaryCodes = List.of();
        } else {
            // Preserve existing secondaries (minus the new primary if a secondary was promoted)
            nextSecondaryCodes = previousSecondaryCodes.stream()
                    .filter(code -> !code.equals(effectivePrimaryCode))
                    .toList();
        }

        encounterDiagnosisRepository.deleteByEncounterIdAndStage(encounterId, stage.name());

        List<EncounterDiagnosis> toSave = new ArrayList<>();
        if (effectivePrimaryCode != null) {
            toSave.add(EncounterDiagnosis.builder()
                    .encounterId(encounterId)
                    .diagnosisStage(stage.name())
                    .icd10Code(effectivePrimaryCode)
                    .isPrimary(true)
                    .displayOrder(0)
                    .diagnosis(icd10Repository.getReferenceById(effectivePrimaryCode))
                    .build());
        }
        for (int i = 0; i < nextSecondaryCodes.size(); i++) {
            String code = nextSecondaryCodes.get(i);
            toSave.add(EncounterDiagnosis.builder()
                    .encounterId(encounterId)
                    .diagnosisStage(stage.name())
                    .icd10Code(code)
                    .isPrimary(false)
                    .displayOrder(i + 1)
                    .diagnosis(icd10Repository.getReferenceById(code))
                    .build());
        }
        if (!toSave.isEmpty()) {
            encounterDiagnosisRepository.saveAllAndFlush(toSave);
        }

        if (!previousSecondaryCodes.equals(nextSecondaryCodes)) {
            changes.change(auditFieldName, String.join(",", previousSecondaryCodes),
                    String.join(",", nextSecondaryCodes));
            return true;
        }
        return false;
    }

    /**
     * Enforces clinical business preconditions for saving examination notes (UC-EXAM-02):
     * - Must be the assigned examining doctor ({@code CLI_004} - DOCTOR_NOT_ASSIGNED).
     * - Encounter must not be already locked/completed ({@code CLI_002} - ENCOUNTER_ALREADY_FINALIZED).
     * - Encounter must be actively in progress ({@code CLI_006} - ENCOUNTER_NOT_IN_PROGRESS).
     */
    private void validateCanWriteExamination(String staffId, ClinicalEncounter encounter) {
        if (encounter.getDoctor() == null || !staffId.equals(encounter.getDoctor().getStaffId())) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        if (Boolean.TRUE.equals(encounter.getIsLocked())) {
            throw new AppException(ClinicalErrorCode.ENCOUNTER_ALREADY_FINALIZED);
        }
        if (!EncounterStatus.IN_PROGRESS.is(encounter.getStatus())) {
            throw new AppException(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS);
        }
    }

    // ------------------------------------------------------------------
    // Sanitized update command payload
    // ------------------------------------------------------------------

    /**
     * Sanitized and trimmed examination update command payload.
     */
    private record ExaminationDraftCommand(String chiefComplaint, String symptoms,
                                           String preliminaryCode, String finalCode,
                                           List<String> secondaryPreliminaryCodes,
                                           List<String> secondaryFinalCodes) {

        static ExaminationDraftCommand from(SaveExaminationRequest request) {
            if (request == null || (request.chiefComplaint() == null && request.clinicalSymptoms() == null
                    && request.preliminaryIcd10Code() == null && request.finalIcd10Code() == null
                    && request.secondaryPreliminaryIcd10Codes() == null
                    && request.secondaryFinalIcd10Codes() == null)) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Cần gửi ít nhất một trường: lý do khám, triệu chứng hoặc mã chẩn đoán");
            }
            String chiefComplaint = request.chiefComplaint() == null ? null : request.chiefComplaint().strip();
            if (chiefComplaint != null && (chiefComplaint.length() < EncounterConstants.CHIEF_COMPLAINT_MIN
                    || chiefComplaint.length() > EncounterConstants.CHIEF_COMPLAINT_MAX)) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Lý do khám phải từ "
                        + EncounterConstants.CHIEF_COMPLAINT_MIN + " đến " + EncounterConstants.CHIEF_COMPLAINT_MAX
                        + " ký tự");
            }
            String symptoms = request.clinicalSymptoms() == null ? null : request.clinicalSymptoms().strip();
            if (symptoms != null && !symptoms.isEmpty() && (symptoms.length() < ClinicalConstants.SYMPTOMS_MIN
                    || symptoms.length() > ClinicalConstants.SYMPTOMS_MAX)) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Triệu chứng lâm sàng phải từ "
                        + ClinicalConstants.SYMPTOMS_MIN + " đến " + ClinicalConstants.SYMPTOMS_MAX + " ký tự");
            }
            return new ExaminationDraftCommand(chiefComplaint, symptoms,
                    normalizedCode(request.preliminaryIcd10Code()),
                    normalizedCode(request.finalIcd10Code()),
                    normalizedCodeList(request.secondaryPreliminaryIcd10Codes()),
                    normalizedCodeList(request.secondaryFinalIcd10Codes()));
        }

        private static String normalizedCode(String code) {
            if (code == null) {
                return null;
            }
            String stripped = code.strip();
            return stripped.isEmpty() ? "" : stripped.toUpperCase(Locale.ROOT);
        }

        private static List<String> normalizedCodeList(List<String> rawCodes) {
            if (rawCodes == null) {
                return null;
            }
            Set<String> unique = new LinkedHashSet<>();
            for (String raw : rawCodes) {
                if (raw == null) {
                    continue;
                }
                String stripped = raw.strip();
                if (!stripped.isEmpty()) {
                    unique.add(stripped.toUpperCase(Locale.ROOT));
                }
            }
            if (unique.size() > ClinicalConstants.MAX_SECONDARY_DIAGNOSES) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Tối đa " + ClinicalConstants.MAX_SECONDARY_DIAGNOSES + " chẩn đoán kèm theo");
            }
            return List.copyOf(unique);
        }

        String symptomsOrNull() {
            return symptoms == null || symptoms.isEmpty() ? null : symptoms;
        }
    }

    /**
     * Resolves the ICD-10 diagnosis entity by code; returns {@code null} when not sent or cleared.
     * Rejects with {@code CLI_003} if the code is invalid or deactivated.
     */
    private Icd10Diagnosis resolveCode(String code) {
        if (code == null || code.isEmpty()) {
            return null;
        }
        return icd10Repository.findById(code)
                .filter(found -> Boolean.TRUE.equals(found.getIsActive()))
                .orElseThrow(() -> new AppException(ClinicalErrorCode.INVALID_ICD10_CODE));
    }

    private List<Icd10Diagnosis> resolveCodes(List<String> codes) {
        if (codes == null) {
            return null;
        }
        List<Icd10Diagnosis> resolved = new ArrayList<>(codes.size());
        for (String code : codes) {
            resolved.add(resolveCode(code));
        }
        return resolved;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ExaminationResponse toExaminationResponse(ClinicalEncounter encounter, boolean editable,
                                                      LocalDate hospitalToday, Instant savedAt) {
        Patient patient = encounter.getPatient();
        String citizenIdMasked = patient == null ? null
                : protector.maskedView(PiiField.CITIZEN_ID, patient.getCitizenId());
        String phoneNumberMasked = patient == null ? null
                : protector.maskedView(PiiField.PHONE_NUMBER, patient.getPhoneNumber());
        String healthInsuranceNumber = patient == null ? null : revealInsuranceNumber(patient);
        String emergencyContactName = patient == null ? null : patient.getEmergencyContactName();
        String emergencyContactPhoneMasked = patient == null ? null
                : protector.maskedView(PiiField.EMERGENCY_CONTACT_PHONE, patient.getEmergencyContactPhone());

        List<EncounterDiagnosis> allDiagnoses =
                encounterDiagnosisRepository.findByEncounterIdWithDiagnosis(encounter.getEncounterId());
        List<ExaminationResponse.Diagnosis> secondaryPreliminary = allDiagnoses.stream()
                .filter(d -> EncounterDiagnosisStage.PRELIMINARY.name().equals(d.getDiagnosisStage())
                        && !Boolean.TRUE.equals(d.getIsPrimary()))
                .map(d -> ExaminationResponse.Diagnosis.from(d.getDiagnosis()))
                .filter(Objects::nonNull)
                .toList();
        List<ExaminationResponse.Diagnosis> secondaryFinal = allDiagnoses.stream()
                .filter(d -> EncounterDiagnosisStage.FINAL.name().equals(d.getDiagnosisStage())
                        && !Boolean.TRUE.equals(d.getIsPrimary()))
                .map(d -> ExaminationResponse.Diagnosis.from(d.getDiagnosis()))
                .filter(Objects::nonNull)
                .toList();

        return ExaminationResponse.from(encounter, editable, hospitalToday, savedAt,
                citizenIdMasked, phoneNumberMasked, healthInsuranceNumber,
                emergencyContactName, emergencyContactPhoneMasked,
                secondaryPreliminary, secondaryFinal);
    }

    private String revealInsuranceNumber(Patient patient) {
        String stored = patient.getHealthInsuranceNumber();
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return protector.reveal(stored);
        } catch (PiiDecryptionException unreadable) {
            log.error("Stored healthInsuranceNumber of patient ID: {} could not be decrypted", patient.getPatientId());
            throw new AppException(PatientErrorCode.PII_DECRYPTION_FAILED, unreadable);
        }
    }

    private String staffIdOf(Caller caller) {
        return accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
    }

    /** Records refusal after the transaction has finished to preserve audit integrity. */
    private void recordRefusal(Caller caller, String action, String encounterId, AppException refusal) {
        audit.recordRefusal(caller.userId(), action, AuditConstants.ENTITY_ENCOUNTER, fitAuditTargetLength(encounterId),
                AuditJson.object().put("reason", refusal.getCode()).build());
    }

    private static String codeOf(Icd10Diagnosis diagnosis) {
        return diagnosis == null ? null : diagnosis.getIcd10Code();
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }

    private static int lengthOf(String text) {
        return text == null ? 0 : text.length();
    }

    /** Truncates identifier to fit the audit table column constraint. */
    private static String fitAuditTargetLength(String id) {
        return id.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? id.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : id;
    }
}
