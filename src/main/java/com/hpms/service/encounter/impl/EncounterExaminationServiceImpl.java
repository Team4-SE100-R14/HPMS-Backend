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
import com.hpms.enums.EncounterStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterExaminationService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.Locale;
import java.util.Objects;

/**
 * Reads and saves the draft of an examination. The visit's row is locked for a save with the same lock the sign-off
 * takes, so a save and a sign-off of one visit run one after the other: a save that comes second finds the visit
 * signed and is refused, and a sign-off that comes second reads what was saved.
 *
 * <p>The codes are checked against the catalog before the transaction opens, so a code that is not in it is refused
 * without a lock being taken. What is recorded in the audit log is only what changed and never the clinical text: the
 * log must not become a second medical record.
 */
@Service
public class EncounterExaminationServiceImpl implements EncounterExaminationService {

    private static final String CARD_EXAMINATION = "examination";

    private final ClinicalEncounterRepository encounterRepository;
    private final Icd10DiagnosisRepository icd10Repository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterExaminationServiceImpl(ClinicalEncounterRepository encounterRepository,
                                           Icd10DiagnosisRepository icd10Repository,
                                           EncounterAccessPolicy accessPolicy,
                                           AccountAuditRecorder audit,
                                           Clock clock,
                                           PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.icd10Repository = icd10Repository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------
    // Reading
    // ------------------------------------------------------------------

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
        ExaminationResponse response = toResponse(encounter, staffId, null);
        // written in this transaction: a read whose audit entry cannot be saved returns nothing
        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object().put("card", CARD_EXAMINATION).build());
        return response;
    }

    // ------------------------------------------------------------------
    // Saving
    // ------------------------------------------------------------------

    @Override
    public ExaminationResponse save(Caller caller, String encounterId, SaveExaminationRequest request) {
        String staffId = staffIdOf(caller);
        Edit edit = Edit.of(request);
        Icd10Diagnosis preliminary = resolveCode(edit.preliminaryCode());
        Icd10Diagnosis finalDiagnosis = resolveCode(edit.finalCode());
        try {
            return transaction.execute(status -> saveInTransaction(caller, encounterId, staffId, edit, preliminary,
                    finalDiagnosis));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_UPDATE, encounterId, refusal);
            throw refusal;
        }
    }

    private ExaminationResponse saveInTransaction(Caller caller, String encounterId, String staffId, Edit edit,
                                                  Icd10Diagnosis preliminary, Icd10Diagnosis finalDiagnosis) {
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        if (!accessPolicy.mayWriteExamination(staffId, encounter)) {
            throw writeRefusal(staffId, encounter);
        }

        AuditJson changes = AuditJson.object();
        boolean changed = false;
        if (edit.chiefComplaint() != null && !edit.chiefComplaint().equals(encounter.getChiefComplaint())) {
            changes.change("chiefComplaintLength", String.valueOf(lengthOf(encounter.getChiefComplaint())),
                    String.valueOf(edit.chiefComplaint().length()));
            encounter.setChiefComplaint(edit.chiefComplaint());
            changed = true;
        }
        if (edit.symptoms() != null && !Objects.equals(edit.symptomsOrNull(), encounter.getClinicalSymptoms())) {
            changes.change("clinicalSymptomsLength", String.valueOf(lengthOf(encounter.getClinicalSymptoms())),
                    String.valueOf(lengthOf(edit.symptomsOrNull())));
            encounter.setClinicalSymptoms(edit.symptomsOrNull());
            changed = true;
        }
        if (edit.preliminaryCode() != null
                && !Objects.equals(codeOf(preliminary), codeOf(encounter.getPreliminaryDiagnosis()))) {
            changes.change("preliminaryIcd10Code", orEmpty(codeOf(encounter.getPreliminaryDiagnosis())),
                    orEmpty(codeOf(preliminary)));
            encounter.setPreliminaryDiagnosis(preliminary == null ? null
                    : icd10Repository.getReferenceById(preliminary.getIcd10Code()));
            changed = true;
        }
        if (edit.finalCode() != null
                && !Objects.equals(codeOf(finalDiagnosis), codeOf(encounter.getFinalDiagnosis()))) {
            changes.change("finalIcd10Code", orEmpty(codeOf(encounter.getFinalDiagnosis())),
                    orEmpty(codeOf(finalDiagnosis)));
            encounter.setFinalDiagnosis(finalDiagnosis == null ? null
                    : icd10Repository.getReferenceById(finalDiagnosis.getIcd10Code()));
            changed = true;
        }

        if (changed) {
            // joins this transaction: the change and its trace are saved together or not at all
            audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                    changes.build());
        }
        return toResponse(encounter, staffId, clock.instant());
    }

    /** Why the caller may not write: not the doctor of the visit, the visit is signed, or it is not in progress. */
    private static AppException writeRefusal(String staffId, ClinicalEncounter encounter) {
        if (encounter.getDoctor() == null || !staffId.equals(encounter.getDoctor().getStaffId())) {
            return new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        if (Boolean.TRUE.equals(encounter.getIsLocked())) {
            return new AppException(ClinicalErrorCode.ENCOUNTER_ALREADY_FINALIZED);
        }
        // the code is the one of the sign-off, whose message speaks of signing; this one says what is asked here
        return new AppException(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS,
                "Chỉ lưu được thông tin khám khi lượt khám đang ở trạng thái Đang khám");
    }

    // ------------------------------------------------------------------
    // What the request says
    // ------------------------------------------------------------------

    /**
     * The request after its fields were checked and trimmed. A {@code null} field was not sent. An empty symptoms text
     * or code means "clear it".
     */
    private record Edit(String chiefComplaint, String symptoms, String preliminaryCode, String finalCode) {

        static Edit of(SaveExaminationRequest request) {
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
            return new Edit(chiefComplaint, symptoms, normalizedCode(request.preliminaryIcd10Code()),
                    normalizedCode(request.finalIcd10Code()));
        }

        private static String normalizedCode(String code) {
            return code == null ? null : code.strip().toUpperCase(Locale.ROOT);
        }

        /** What is stored for the symptoms: the text, or nothing when it was cleared. */
        String symptomsOrNull() {
            return symptoms == null || symptoms.isEmpty() ? null : symptoms;
        }
    }

    /**
     * The catalog entry for a code the doctor chose; {@code null} when the field was not sent or is to be cleared. A
     * code that is not in the catalog, or is no longer in use, is refused: a diagnosis is always a code of the catalog.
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
    // The answer
    // ------------------------------------------------------------------

    private ExaminationResponse toResponse(ClinicalEncounter encounter, String staffId, Instant savedAt) {
        LocalDate hospitalToday = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        var patient = encounter.getPatient();
        return new ExaminationResponse(
                encounter.getEncounterId(),
                encounter.getStatus(),
                accessPolicy.mayWriteExamination(staffId, encounter),
                new ExaminationResponse.Patient(patient.getPatientId(), patient.getFullName(),
                        Period.between(patient.getDateOfBirth(), hospitalToday).getYears(), patient.getGender()),
                encounter.getQueueNumber(),
                encounter.getDepartment() == null ? null : encounter.getDepartment().getDepartmentCode(),
                encounter.getStartedAt(),
                encounter.getChiefComplaint(),
                encounter.getClinicalSymptoms(),
                toDiagnosis(encounter.getPreliminaryDiagnosis()),
                toDiagnosis(encounter.getFinalDiagnosis()),
                savedAt);
    }

    private static ExaminationResponse.Diagnosis toDiagnosis(Icd10Diagnosis diagnosis) {
        return diagnosis == null ? null
                : new ExaminationResponse.Diagnosis(diagnosis.getIcd10Code(), diagnosis.getDiseaseNameVi());
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private String staffIdOf(Caller caller) {
        return accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
    }

    /** A refusal is recorded after the transaction has ended, so that the record is kept. */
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

    /** An id the client sent is cut to what the audit column holds before it is recorded. */
    private static String fitAuditTargetLength(String id) {
        return id.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? id.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : id;
    }
}
