package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.encounter.DeactivateAllergyRequest;
import com.hpms.dto.request.encounter.RecordAllergyRequest;
import com.hpms.dto.request.encounter.RecordMedicalHistoryRequest;
import com.hpms.dto.request.encounter.UpdateBloodProfileRequest;
import com.hpms.dto.request.encounter.UpdateMedicalHistoryRequest;
import com.hpms.dto.response.encounter.BloodProfileResponse;
import com.hpms.dto.response.encounter.DeactivatedAllergyResponse;
import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.dto.response.encounter.MedicalHistoryEntryResponse;
import com.hpms.dto.response.encounter.RecordedAllergyResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.DrugAllergyHistory;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.MedicalHistory;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.enums.AllergySeverity;
import com.hpms.enums.MedicalHistoryStatus;
import com.hpms.enums.PrescriptionStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.MedicalHistoryRepository;
import com.hpms.repository.patient.MedicalHistoryRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.prescription.MedicationRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterHealthRecordService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.IngredientMatcher;
import com.hpms.util.TextUtil;
import com.hpms.util.VietnameseText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Lets the doctor who is examining a visit read the health record of its patient and keep it up to date. The visit decides
 * which patient it is, so a doctor cannot reach the record of any other patient, and only the doctor of a visit that
 * is in progress (or waiting for results) and not locked is let in.
 *
 * <p>The allergies and the conditions come only from what doctors entered in the two tables of the record; diagnoses
 * of visits are not added to them.
 *
 * <p>Each read or change and its audit entry are one transaction, so nothing happens that was not recorded. A refusal is
 * recorded after that transaction has ended, so that it is kept.
 */
@Service
public class EncounterHealthRecordServiceImpl implements EncounterHealthRecordService {

    private static final Logger log = LoggerFactory.getLogger(EncounterHealthRecordServiceImpl.class);
    private static final Set<String> VALID_BLOOD_TYPES = Set.of("A", "B", "AB", "O");
    private static final Set<String> VALID_RH_FACTORS = Set.of("Rh+", "Rh-");

    private final ClinicalEncounterRepository encounterRepository;
    private final HealthRecordRepository healthRecordRepository;
    private final DrugAllergyHistoryRepository allergyRepository;
    private final MedicalHistoryRepository historyRepository;
    private final PatientRepository patientRepository;
    private final Icd10DiagnosisRepository icd10Repository;
    private final MedicationRepository medicationRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final CodeGenerator codeGenerator;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterHealthRecordServiceImpl(ClinicalEncounterRepository encounterRepository,
                                            HealthRecordRepository healthRecordRepository,
                                            DrugAllergyHistoryRepository allergyRepository,
                                            MedicalHistoryRepository historyRepository,
                                            PatientRepository patientRepository,
                                            Icd10DiagnosisRepository icd10Repository,
                                            MedicationRepository medicationRepository,
                                            PrescriptionRepository prescriptionRepository,
                                            EncounterAccessPolicy accessPolicy,
                                            AccountAuditRecorder audit,
                                            CodeGenerator codeGenerator,
                                            Clock clock,
                                            PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.healthRecordRepository = healthRecordRepository;
        this.allergyRepository = allergyRepository;
        this.historyRepository = historyRepository;
        this.patientRepository = patientRepository;
        this.icd10Repository = icd10Repository;
        this.medicationRepository = medicationRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.codeGenerator = codeGenerator;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public ExaminationHealthRecordResponse read(Caller caller, String encounterId) {
        try {
            String staffId = staffIdOf(caller);
            RecordReadResult readResult = transaction.execute(status -> readInTransaction(caller, encounterId, staffId));
            if (readResult.response() == null) {
                // the record that every patient is given when registered is not there: make it, then read again
                createMissingRecord(readResult.patientId(), caller.userId());
                readResult = transaction.execute(status -> readInTransaction(caller, encounterId, staffId));
                if (readResult.response() == null) {
                    throw new AppException(EncounterErrorCode.HEALTH_RECORD_MISSING);
                }
            }
            return readResult.response();
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HEALTH_RECORD, encounterId, refusal);
            throw refusal;
        }
    }

    @Override
    public RecordedAllergyResponse recordAllergy(Caller caller, String encounterId, RecordAllergyRequest request) {
        try {
            String staffId = staffIdOf(caller);
            return transaction.execute(status -> recordAllergyInTransaction(caller, encounterId, staffId, request));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_DRUG_ALLERGY, encounterId, refusal);
            throw refusal;
        }
    }

    @Override
    public MedicalHistoryEntryResponse recordMedicalHistory(Caller caller, String encounterId,
                                                               RecordMedicalHistoryRequest request) {
        try {
            String staffId = staffIdOf(caller);
            String patientWithoutRecord = transaction.execute(
                    status -> findPatientWithoutRecord(encounterId, staffId));
            if (patientWithoutRecord != null) {
                createMissingRecord(patientWithoutRecord, caller.userId());
            }
            return transaction.execute(
                    status -> recordMedicalHistoryInTransaction(caller, encounterId, staffId, request));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_MEDICAL_HISTORY, encounterId,
                    refusal);
            throw refusal;
        }
    }

    @Override
    public DeactivatedAllergyResponse deactivateAllergy(Caller caller, String encounterId, String allergyId,
                                                        DeactivateAllergyRequest request) {
        try {
            String staffId = staffIdOf(caller);
            return transaction.execute(
                    status -> deactivateAllergyInTransaction(caller, encounterId, staffId, allergyId, request));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_DRUG_ALLERGY, encounterId,
                    refusal);
            throw refusal;
        }
    }

    @Override
    public MedicalHistoryEntryResponse updateMedicalHistory(Caller caller, String encounterId, String historyId,
                                                            UpdateMedicalHistoryRequest request) {
        try {
            String staffId = staffIdOf(caller);
            return transaction.execute(
                    status -> updateMedicalHistoryInTransaction(caller, encounterId, staffId, historyId, request));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_MEDICAL_HISTORY, encounterId,
                    refusal);
            throw refusal;
        }
    }

    @Override
    public BloodProfileResponse updateBloodProfile(Caller caller, String encounterId,
                                                   UpdateBloodProfileRequest request) {
        try {
            String staffId = staffIdOf(caller);
            String patientWithoutRecord = transaction.execute(
                    status -> findPatientWithoutRecord(encounterId, staffId));
            if (patientWithoutRecord != null) {
                createMissingRecord(patientWithoutRecord, caller.userId());
            }
            return transaction.execute(
                    status -> updateBloodProfileInTransaction(caller, encounterId, staffId, request));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_HEALTH_RECORD, encounterId,
                    refusal);
            throw refusal;
        }
    }

    private BloodProfileResponse updateBloodProfileInTransaction(Caller caller, String encounterId, String staffId,
                                                                 UpdateBloodProfileRequest request) {
        ClinicalEncounter encounter = lockExaminedEncounter(encounterId, staffId);
        HealthRecord record = requireOpenRecord(encounter.getPatient().getPatientId());

        String nextBloodType = request.bloodType();
        String nextRhFactor = request.rhFactor();
        if (nextBloodType != null && !VALID_BLOOD_TYPES.contains(nextBloodType)) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Nhóm máu chỉ nhận một trong các giá trị: A, B, AB, O");
        }
        if (nextRhFactor != null && !VALID_RH_FACTORS.contains(nextRhFactor)) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Yếu tố Rh chỉ nhận giá trị: Rh+ hoặc Rh-");
        }

        AuditJson changes = AuditJson.object().put("encounterId", encounterId);
        boolean changed = false;
        if (!Objects.equals(nextBloodType, record.getBloodType())) {
            changes.change("bloodType", record.getBloodType(), nextBloodType);
            record.setBloodType(nextBloodType);
            changed = true;
        }
        if (!Objects.equals(nextRhFactor, record.getRhFactor())) {
            changes.change("rhFactor", record.getRhFactor(), nextRhFactor);
            record.setRhFactor(nextRhFactor);
            changed = true;
        }
        if (changed) {
            record.setUpdatedAt(clock.instant());
            healthRecordRepository.save(record);
            audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_HEALTH_RECORD,
                    record.getRecordId(), changes.build());
        }
        return new BloodProfileResponse(record.getRecordId(), record.getBloodType(), record.getRhFactor());
    }

    /** Keeps the entry but stops it from applying, and makes the safety check of the visit's draft outdated. */
    private DeactivatedAllergyResponse deactivateAllergyInTransaction(Caller caller, String encounterId,
                                                                      String staffId, String allergyId,
                                                                      DeactivateAllergyRequest request) {
        ClinicalEncounter encounter = lockExaminedEncounter(encounterId, staffId);
        requireOpenRecord(encounter.getPatient().getPatientId());
        DrugAllergyHistory allergy = allergyRepository
                .findByAllergyIdAndPatient_PatientIdAndIsActiveTrue(allergyId, encounter.getPatient().getPatientId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.HEALTH_RECORD_ENTRY_NOT_FOUND));
        Instant now = clock.instant();
        allergy.setIsActive(false);
        allergy.setDeactivatedByStaffId(staffId);
        allergy.setDeactivatedAt(now);
        allergy.setDeactivationReason(TextUtil.blankToNull(request.reason()));
        allergy.setUpdatedAt(now);
        int draftsToRecheck = prescriptionRepository.markChanged(encounterId, PrescriptionStatus.DRAFT.name(), now);

        // the reason is free text that may hold clinical data: it stays in the entry and out of the audit
        audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_DRUG_ALLERGY, allergyId,
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .change("active", "true", "false")
                        .put("severity", allergy.getSeverity())
                        .put("draftPrescriptionsToRecheck", String.valueOf(draftsToRecheck))
                        .build());
        return DeactivatedAllergyResponse.from(allergy);
    }

    /** Saves what changed of the condition; sending what is already there changes and records nothing. */
    private MedicalHistoryEntryResponse updateMedicalHistoryInTransaction(Caller caller, String encounterId,
                                                                          String staffId, String historyId,
                                                                          UpdateMedicalHistoryRequest request) {
        if (request.status() == null && request.description() == null) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Cần gửi ít nhất một trường: tình trạng bệnh hoặc mô tả");
        }
        ClinicalEncounter encounter = lockExaminedEncounter(encounterId, staffId);
        HealthRecord record = requireOpenRecord(encounter.getPatient().getPatientId());
        MedicalHistory history = historyRepository
                .findByHistoryIdAndHealthRecord_RecordId(historyId, record.getRecordId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.HEALTH_RECORD_ENTRY_NOT_FOUND));

        AuditJson changes = AuditJson.object().put("encounterId", encounterId);
        boolean changed = false;
        if (request.status() != null && !request.status().is(history.getStatus())) {
            if (request.status() == MedicalHistoryStatus.ONGOING && isOngoingInAnotherEntry(record, history)) {
                throw new AppException(EncounterErrorCode.MEDICAL_HISTORY_ALREADY_RECORDED);
            }
            changes.change("status", history.getStatus(), request.status().name());
            history.setStatus(request.status().name());
            changed = true;
        }
        String description = TextUtil.blankToNull(request.description());
        if (request.description() != null && !Objects.equals(description, history.getDescription())) {
            changes.changed("description");
            history.setDescription(description);
            changed = true;
        }
        if (changed) {
            history.setUpdatedAt(clock.instant());
            audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_MEDICAL_HISTORY,
                    historyId, changes.build());
        }
        boolean chronicDisease = history.getIcd10Code() != null && icd10Repository.findById(history.getIcd10Code())
                .map(diagnosis -> Boolean.TRUE.equals(diagnosis.getIsChronicDisease())).orElse(false);
        return MedicalHistoryEntryResponse.from(history, chronicDisease);
    }

    /** Whether the same disease is already ongoing in another entry of the record. */
    private boolean isOngoingInAnotherEntry(HealthRecord record, MedicalHistory history) {
        return historyRepository.findRowsByRecordId(record.getRecordId()).stream()
                .filter(existing -> !existing.historyId().equals(history.getHistoryId()))
                .filter(existing -> MedicalHistoryStatus.ONGOING.is(existing.status()))
                .anyMatch(existing -> isSameCondition(existing, history.getIcd10Code(), history.getConditionName()));
    }

    /** The health record of the patient, as long as it still takes entries and changes. */
    private HealthRecord requireOpenRecord(String patientId) {
        HealthRecord record = healthRecordRepository.findByPatient_PatientId(patientId)
                .orElseThrow(() -> new AppException(EncounterErrorCode.HEALTH_RECORD_MISSING));
        if (InpatientConstants.LOCKED_HEALTH_RECORD_STATUS.equals(record.getStatus())) {
            throw new AppException(EncounterErrorCode.HEALTH_RECORD_LOCKED);
        }
        return record;
    }

    /** Saves the allergy and makes the safety check of the visit's draft prescription outdated. */
    private RecordedAllergyResponse recordAllergyInTransaction(Caller caller, String encounterId, String staffId,
                                                               RecordAllergyRequest request) {
        // drawn first: the generator clears the persistence context, which would detach what is loaded before it
        String allergyId = codeGenerator.next(PatientConstants.ALLERGY_CODE_PREFIX);
        ClinicalEncounter encounter = lockExaminedEncounter(encounterId, staffId);
        Patient patient = encounter.getPatient();
        requireOpenRecord(patient.getPatientId());
        Instant now = clock.instant();
        LocalDate recordedDate = request.recordedDate() == null ? hospitalDateOf(now) : request.recordedDate();
        requirePossibleDate(recordedDate, patient, now, "Ngày ghi nhận dị ứng");

        List<String> formularyIngredients = medicationRepository.findByIsActiveTrue().stream()
                .map(Medication::getActiveIngredient).toList();
        String ingredient = toFormularySpelling(request.activeIngredient(), formularyIngredients);
        if (isAllergyCovered(patient.getPatientId(), ingredient, request.severity())) {
            throw new AppException(EncounterErrorCode.ALLERGY_ALREADY_RECORDED);
        }

        DrugAllergyHistory allergy = allergyRepository.save(DrugAllergyHistory.builder()
                .allergyId(allergyId)
                .patient(patient)
                .activeIngredient(ingredient)
                .severity(request.severity().name())
                .clinicalManifestation(TextUtil.blankToNull(request.clinicalManifestation()))
                .recordedDate(recordedDate)
                .recordedByStaffId(staffId)
                .encounterId(encounterId)
                .createdAt(now)
                .updatedAt(now)
                .build());
        int draftsToRecheck = prescriptionRepository.markChanged(encounterId, PrescriptionStatus.DRAFT.name(), now);

        // what the patient is allergic to is clinical data, so the audit names the entry and not the substance
        audit.record(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_DRUG_ALLERGY, allergyId,
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .put("severity", allergy.getSeverity())
                        .put("draftPrescriptionsToRecheck", String.valueOf(draftsToRecheck))
                        .build());
        boolean matchesFormulary = formularyIngredients.stream()
                .anyMatch(known -> IngredientMatcher.matchesAllergen(known, ingredient));
        return RecordedAllergyResponse.from(allergy, matchesFormulary);
    }

    /** Saves the condition, named after the ICD-10 catalog when a code was chosen. */
    private MedicalHistoryEntryResponse recordMedicalHistoryInTransaction(Caller caller, String encounterId,
                                                                             String staffId,
                                                                             RecordMedicalHistoryRequest request) {
        // drawn first: the generator clears the persistence context, which would detach what is loaded before it
        String historyId = codeGenerator.next(PatientConstants.MEDICAL_HISTORY_CODE_PREFIX);
        ClinicalEncounter encounter = lockExaminedEncounter(encounterId, staffId);
        Patient patient = encounter.getPatient();
        Instant now = clock.instant();
        requirePossibleDate(request.diagnosisDate(), patient, now, "Ngày chẩn đoán");

        Icd10Diagnosis diagnosis = findActiveDiagnosis(TextUtil.normalizeCode(request.icd10Code()));
        String icd10Code = diagnosis == null ? null : diagnosis.getIcd10Code();
        String conditionName = diagnosis == null ? TextUtil.collapseWhitespace(request.conditionName())
                : diagnosis.getDiseaseNameVi();
        if (conditionName == null) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Cần chọn mã ICD-10 hoặc nhập tên bệnh");
        }

        HealthRecord record = requireOpenRecord(patient.getPatientId());
        boolean alreadyRecorded = historyRepository.findRowsByRecordId(record.getRecordId()).stream()
                .filter(existing -> isSameCondition(existing, icd10Code, conditionName))
                .anyMatch(existing -> existing.diagnosisDate().equals(request.diagnosisDate())
                        || (request.status() == MedicalHistoryStatus.ONGOING
                                && MedicalHistoryStatus.ONGOING.is(existing.status())));
        if (alreadyRecorded) {
            throw new AppException(EncounterErrorCode.MEDICAL_HISTORY_ALREADY_RECORDED);
        }

        MedicalHistory history = historyRepository.save(MedicalHistory.builder()
                .historyId(historyId)
                .healthRecord(record)
                .icd10Code(icd10Code)
                .conditionName(conditionName)
                .diagnosisDate(request.diagnosisDate())
                .description(TextUtil.blankToNull(request.description()))
                .status(request.status().name())
                .recordedByStaffId(staffId)
                .encounterId(encounterId)
                .createdAt(now)
                .updatedAt(now)
                .build());
        audit.record(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_MEDICAL_HISTORY, historyId,
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .put("status", history.getStatus())
                        .put("hasIcd10Code", String.valueOf(icd10Code != null))
                        .build());
        return MedicalHistoryEntryResponse.from(history,
                diagnosis != null && Boolean.TRUE.equals(diagnosis.getIsChronicDisease()));
    }

    /**
     * Locks the visit, so that it cannot be signed off while its patient's record is being changed, and
     * lets in only the doctor who is examining it.
     */
    private ClinicalEncounter lockExaminedEncounter(String encounterId, String staffId) {
        return requireExaminingDoctor(staffId, encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND)));
    }

    private ClinicalEncounter requireExaminingDoctor(String staffId, ClinicalEncounter encounter) {
        if (!accessPolicy.mayReadExamination(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        return encounter;
    }

    /** The patient of the visit when they have no health record yet, otherwise {@code null}. */
    private String findPatientWithoutRecord(String encounterId, String staffId) {
        ClinicalEncounter encounter = requireExaminingDoctor(staffId, encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND)));
        String patientId = encounter.getPatient().getPatientId();
        return healthRecordRepository.findByPatient_PatientId(patientId).isPresent() ? null : patientId;
    }

    private String staffIdOf(Caller caller) {
        return accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
    }

    /** The catalog entry of a code that may still be chosen; {@code null} when no code was sent. */
    private Icd10Diagnosis findActiveDiagnosis(String icd10Code) {
        if (icd10Code == null) {
            return null;
        }
        return icd10Repository.findById(icd10Code)
                .filter(found -> Boolean.TRUE.equals(found.getIsActive()))
                .orElseThrow(() -> new AppException(ClinicalErrorCode.INVALID_ICD10_CODE));
    }

    /** Whether the patient already has this substance on record with the same or a worse severity. */
    private boolean isAllergyCovered(String patientId, String ingredient, AllergySeverity severity) {
        String searchForm = VietnameseText.toSearchForm(ingredient);
        return allergyRepository.findActiveByPatientId(patientId).stream()
                .filter(existing -> searchForm.equals(VietnameseText.toSearchForm(existing.activeIngredient())))
                .anyMatch(existing -> AllergySeverity.rankOf(existing.severity()) <= severity.rank());
    }

    /** The same ICD-10 code, or the same name when either of the two was entered without a code. */
    private static boolean isSameCondition(MedicalHistoryRow existing, String icd10Code, String conditionName) {
        if (icd10Code != null && existing.icd10Code() != null) {
            return icd10Code.equals(existing.icd10Code());
        }
        return VietnameseText.toSearchForm(conditionName)
                .equals(VietnameseText.toSearchForm(existing.conditionName()));
    }

    /**
     * Writes a substance the way the formulary does, so that one substance has one spelling. A substance that is not
     * in the formulary is kept as typed: the patient is allergic to it all the same.
     */
    private static String toFormularySpelling(String typedIngredient, List<String> formularyIngredients) {
        String ingredient = TextUtil.collapseWhitespace(typedIngredient);
        String searchForm = VietnameseText.toSearchForm(ingredient);
        return formularyIngredients.stream()
                .filter(known -> searchForm.equals(VietnameseText.toSearchForm(known)))
                .findFirst().orElse(ingredient);
    }

    /** A date in a patient's history lies between the day they were born and today in the hospital's calendar. */
    private static void requirePossibleDate(LocalDate date, Patient patient, Instant now, String fieldLabel) {
        if (date.isAfter(hospitalDateOf(now))) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, fieldLabel + " không được ở tương lai");
        }
        if (patient.getDateOfBirth() != null && date.isBefore(patient.getDateOfBirth())) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    fieldLabel + " không được trước ngày sinh của bệnh nhân");
        }
    }

    private static LocalDate hospitalDateOf(Instant instant) {
        return instant.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
    }

    private void recordRefusal(Caller caller, String action, String entity, String encounterId, AppException refusal) {
        audit.recordRefusal(caller.userId(), action, entity, fitAuditTargetLength(encounterId),
                AuditJson.object().put("reason", refusal.getCode()).build());
    }

    private RecordReadResult readInTransaction(Caller caller, String encounterId, String staffId) {
        ClinicalEncounter encounter = requireExaminingDoctor(staffId, encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND)));
        String patientId = encounter.getPatient().getPatientId();
        HealthRecord record = healthRecordRepository.findByPatient_PatientId(patientId).orElse(null);
        if (record == null) {
            return RecordReadResult.missing(patientId);
        }

        List<ExaminationHealthRecordResponse.Allergy> allergies = allergyRepository.findActiveByPatientId(patientId)
                .stream()
                .sorted(Comparator.comparingInt((DrugAllergyRow row) -> AllergySeverity.rankOf(row.severity())))
                .map(ExaminationHealthRecordResponse.Allergy::from)
                .toList();
        List<ExaminationHealthRecordResponse.MedicalHistoryItem> history = historyRepository
                .findRowsByRecordId(record.getRecordId()).stream()
                .map(ExaminationHealthRecordResponse.MedicalHistoryItem::from)
                .toList();

        // what was read is counted, never written out
        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HEALTH_RECORD, patientId,
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .put("allergyCount", String.valueOf(allergies.size()))
                        .put("medicalHistoryCount", String.valueOf(history.size()))
                        .build());
        return RecordReadResult.found(new ExaminationHealthRecordResponse(encounterId, patientId, record.getRecordId(),
                record.getStatus(), record.getLockReason(), record.getBloodType(), record.getRhFactor(),
                allergies, history));
    }

    /**
     * Gives the patient the health record they should have had since registration. It is a serious fault that is
     * logged as such; the visit goes on. Two doctors reaching this at once are settled by the one record allowed per
     * patient: the one that loses finds the record made by the other.
     */
    private void createMissingRecord(String patientId, String actorUserId) {
        log.error("Patient ID: {} has no health record; an empty one is created so that the visit can go on", patientId);
        try {
            transaction.executeWithoutResult(status -> {
                Instant now = clock.instant();
                String recordId = codeGenerator.next(PatientConstants.HEALTH_RECORD_CODE_PREFIX);
                healthRecordRepository.saveAndFlush(HealthRecord.builder()
                        .recordId(recordId)
                        .patient(patientRepository.getReferenceById(patientId))
                        .createdDate(hospitalDateOf(now))
                        .createdAt(now)
                        .updatedAt(now)
                        .build());
                audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_HEALTH_RECORD, patientId,
                        AuditJson.object()
                                .put("healthRecordId", recordId)
                                .put("reason", "MISSING_WHEN_READ")
                                .build());
            });
        } catch (DataIntegrityViolationException createdByAnotherRequest) {
            log.info("The health record of patient ID: {} was created by another request", patientId);
        }
    }

    /** An id the client sent is cut to what the audit column holds before it is recorded. */
    private static String fitAuditTargetLength(String id) {
        return id.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? id.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : id;
    }

    /** What one pass of the transaction found: the record that was read, or the patient who has none. */
    private record RecordReadResult(ExaminationHealthRecordResponse response, String patientId) {
        static RecordReadResult found(ExaminationHealthRecordResponse response) {
            return new RecordReadResult(response, response.patientId());
        }

        static RecordReadResult missing(String patientId) {
            return new RecordReadResult(null, patientId);
        }
    }
}
