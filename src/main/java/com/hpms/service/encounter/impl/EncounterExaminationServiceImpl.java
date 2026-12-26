package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.encounter.SaveExaminationRequest;
import com.hpms.dto.response.encounter.ExaminationResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterExaminationService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;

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
    private final Icd10DiagnosisRepository icd10Repository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final PiiProtector protector;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterExaminationServiceImpl(ClinicalEncounterRepository encounterRepository,
                                           Icd10DiagnosisRepository icd10Repository,
                                           EncounterAccessPolicy accessPolicy,
                                           AccountAuditRecorder audit,
                                           PiiProtector protector,
                                           Clock clock,
                                           PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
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
        try {
            return transaction.execute(status -> saveInTransaction(caller, encounterId, staffId, draftCommand,
                    preliminary, finalDiagnosis));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_UPDATE, encounterId, refusal);
            throw refusal;
        }
    }

    private ExaminationResponse saveInTransaction(Caller caller, String encounterId, String staffId,
                                                  ExaminationDraftCommand draftCommand,
                                                  Icd10Diagnosis preliminary, Icd10Diagnosis finalDiagnosis) {
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        validateCanWriteExamination(staffId, encounter);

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
        if (draftCommand.preliminaryCode() != null
                && !Objects.equals(codeOf(preliminary), codeOf(encounter.getPreliminaryDiagnosis()))) {
            changes.change("preliminaryIcd10Code", orEmpty(codeOf(encounter.getPreliminaryDiagnosis())),
                    orEmpty(codeOf(preliminary)));
            encounter.setPreliminaryDiagnosis(preliminary == null ? null
                    : icd10Repository.getReferenceById(preliminary.getIcd10Code()));
            changed = true;
        }
        if (draftCommand.finalCode() != null
                && !Objects.equals(codeOf(finalDiagnosis), codeOf(encounter.getFinalDiagnosis()))) {
            changes.change("finalIcd10Code", orEmpty(codeOf(encounter.getFinalDiagnosis())),
                    orEmpty(codeOf(finalDiagnosis)));
            encounter.setFinalDiagnosis(finalDiagnosis == null ? null
                    : icd10Repository.getReferenceById(finalDiagnosis.getIcd10Code()));
            changed = true;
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
                                           String preliminaryCode, String finalCode) {

        static ExaminationDraftCommand from(SaveExaminationRequest request) {
            if (request == null || (request.chiefComplaint() == null && request.clinicalSymptoms() == null
                    && request.preliminaryIcd10Code() == null && request.finalIcd10Code() == null)) {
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
                    normalizedCode(request.finalIcd10Code()));
        }

        private static String normalizedCode(String code) {
            if (code == null) {
                return null;
            }
            String stripped = code.strip();
            return stripped.isEmpty() ? "" : stripped.toUpperCase(Locale.ROOT);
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
        return ExaminationResponse.from(encounter, editable, hospitalToday, savedAt,
                citizenIdMasked, phoneNumberMasked, healthInsuranceNumber,
                emergencyContactName, emergencyContactPhoneMasked);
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
