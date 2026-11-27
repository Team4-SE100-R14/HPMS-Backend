package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.enums.EncounterStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.consultation.ChronicConditionRow;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.MedicalHistoryRepository;
import com.hpms.repository.patient.MedicalHistoryRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterHealthRecordService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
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
import java.util.Set;

/**
 * Lets the doctor who is examining a visit read the health record of its patient. The visit decides which patient is
 * read, so a doctor cannot ask for the record of any other patient, and only the doctor of a visit that is in progress
 * (or waiting for results) and not locked is let in.
 *
 * <p>The read and its audit entry are one transaction, so nothing is returned that was not recorded. A refusal is
 * recorded after that transaction has ended, so that it is kept.
 */
@Service
public class EncounterHealthRecordServiceImpl implements EncounterHealthRecordService {

    private static final Logger log = LoggerFactory.getLogger(EncounterHealthRecordServiceImpl.class);

    /** The most severe first; a severity this list does not know goes last. */
    private static final List<String> SEVERITY_ORDER = List.of("ANAPHYLAXIS", "SEVERE", "MODERATE", "MILD");

    /** The visits a doctor is examining: in progress, or waiting for the results of the tests the doctor ordered. */
    private static final Set<String> EXAMINING = Set.of(
            EncounterStatus.IN_PROGRESS.name(), EncounterStatus.AWAITING_LAB.name());

    private final ClinicalEncounterRepository encounterRepository;
    private final HealthRecordRepository healthRecordRepository;
    private final DrugAllergyHistoryRepository allergyRepository;
    private final MedicalHistoryRepository historyRepository;
    private final PatientRepository patientRepository;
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
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.codeGenerator = codeGenerator;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public ExaminationHealthRecordResponse read(Caller caller, String encounterId) {
        try {
            String staffId = accessPolicy.staffIdOf(caller.userId())
                    .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
            Reading reading = transaction.execute(status -> readInTransaction(caller, encounterId, staffId));
            if (reading.response() == null) {
                // the record that every patient is given when registered is not there: make it, then read again
                createMissingRecord(reading.patientId(), caller.userId());
                reading = transaction.execute(status -> readInTransaction(caller, encounterId, staffId));
                if (reading.response() == null) {
                    throw new AppException(EncounterErrorCode.HEALTH_RECORD_MISSING);
                }
            }
            return reading.response();
        } catch (AppException refusal) {
            audit.recordRefusal(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HEALTH_RECORD,
                    fitAuditTargetLength(encounterId), AuditJson.object().put("reason", refusal.getCode()).build());
            throw refusal;
        }
    }

    private Reading readInTransaction(Caller caller, String encounterId, String staffId) {
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        if (!isExaminedBy(encounter, staffId)) {
            throw new AppException(EncounterErrorCode.HEALTH_RECORD_FORBIDDEN);
        }
        String patientId = encounter.getPatient().getPatientId();
        HealthRecord record = healthRecordRepository.findByPatient_PatientId(patientId).orElse(null);
        if (record == null) {
            return Reading.missingFor(patientId);
        }

        List<ExaminationHealthRecordResponse.Allergy> allergies = allergyRepository.findActiveByPatientId(patientId)
                .stream()
                .sorted(Comparator.comparingInt((DrugAllergyRow row) -> severityRank(row.severity())))
                .map(EncounterHealthRecordServiceImpl::toAllergy)
                .toList();
        List<ExaminationHealthRecordResponse.ChronicCondition> chronicConditions = encounterRepository
                .findChronicConditions(patientId, EncounterStatus.COMPLETED.name()).stream()
                .map(EncounterHealthRecordServiceImpl::toChronicCondition)
                .toList();
        List<ExaminationHealthRecordResponse.MedicalHistoryItem> history = historyRepository
                .findRowsByRecordId(record.getRecordId()).stream()
                .map(EncounterHealthRecordServiceImpl::toHistoryItem)
                .toList();

        // what was read is counted, never written out
        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HEALTH_RECORD, patientId,
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .put("allergyCount", String.valueOf(allergies.size()))
                        .put("chronicConditionCount", String.valueOf(chronicConditions.size()))
                        .put("medicalHistoryCount", String.valueOf(history.size()))
                        .build());
        return Reading.of(new ExaminationHealthRecordResponse(encounterId, patientId, record.getRecordId(),
                allergies, chronicConditions, history));
    }

    /** The doctor of the visit, while it is in progress or waiting for results and has not been locked. */
    private static boolean isExaminedBy(ClinicalEncounter encounter, String staffId) {
        return encounter.getDoctor() != null
                && staffId.equals(encounter.getDoctor().getStaffId())
                && EXAMINING.contains(encounter.getStatus())
                && !Boolean.TRUE.equals(encounter.getIsLocked());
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
                        .createdDate(now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate())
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

    private static int severityRank(String severity) {
        int rank = SEVERITY_ORDER.indexOf(severity);
        return rank < 0 ? SEVERITY_ORDER.size() : rank;
    }

    private static ExaminationHealthRecordResponse.Allergy toAllergy(DrugAllergyRow row) {
        return new ExaminationHealthRecordResponse.Allergy(row.activeIngredient(), row.severity(),
                row.clinicalManifestation(), row.recordedDate());
    }

    private static ExaminationHealthRecordResponse.ChronicCondition toChronicCondition(ChronicConditionRow row) {
        return new ExaminationHealthRecordResponse.ChronicCondition(row.icd10Code(), row.diseaseName(),
                dateOf(row.firstDiagnosedAt()), dateOf(row.lastDiagnosedAt()));
    }

    private static ExaminationHealthRecordResponse.MedicalHistoryItem toHistoryItem(MedicalHistoryRow row) {
        return new ExaminationHealthRecordResponse.MedicalHistoryItem(row.conditionName(), row.diagnosisDate(),
                row.description(), row.status());
    }

    private static LocalDate dateOf(Instant instant) {
        return instant.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
    }

    /** An id the client sent is cut to what the audit column holds before it is recorded. */
    private static String fitAuditTargetLength(String id) {
        return id.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? id.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : id;
    }

    /** What one pass of the transaction found: the record that was read, or the patient who has none. */
    private record Reading(ExaminationHealthRecordResponse response, String patientId) {
        static Reading of(ExaminationHealthRecordResponse response) {
            return new Reading(response, response.patientId());
        }

        static Reading missingFor(String patientId) {
            return new Reading(null, patientId);
        }
    }
}
