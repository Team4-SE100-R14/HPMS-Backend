package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.inpatient.AdmitPatientRequest;
import com.hpms.dto.response.inpatient.AdmissionResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.enums.EncounterDisposition;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.InpatientStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.mapper.InpatientMapper;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.inpatient.InpatientAdmissionService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.SecretTokenUtil;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Admits the patient of a visit as an inpatient: signs the visit off and locks it, and creates the inpatient record
 * in the {@code INITIALIZED} state, where it waits for a bed.
 *
 * <p><b>Transaction.</b> The visit's row lock ({@code SELECT ... FOR UPDATE}) is the mutex: a second admission of
 * the same visit waits for it and then finds the visit completed. Isolation is READ COMMITTED, so every check after
 * the lock sees what committed while the lock was awaited. Looking up the caller and writing the trace of a refusal
 * happen outside the write transaction, so a connection is held only while the lock is.
 *
 * <p><b>Retries.</b> The client sends an {@code Idempotency-Key}. A request whose key and content match the record
 * the visit was already admitted with is answered with that record. Two identical requests running at once are
 * ordered by the row lock: the second finds the record of the first and answers like a retry.
 */
@Service
public class InpatientAdmissionServiceImpl implements InpatientAdmissionService {

    private static final Pattern IDEMPOTENCY_KEY_FORMAT = Pattern.compile(ClinicalConstants.IDEMPOTENCY_KEY_PATTERN);

    private final ClinicalEncounterRepository encounterRepository;
    private final InpatientRecordRepository inpatientRepository;
    private final DepartmentRepository departmentRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final Icd10DiagnosisRepository diagnosisRepository;
    private final ParaclinicalOrderRepository paraclinicalOrderRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate writeTransaction;
    private final TransactionTemplate readTransaction;

    public InpatientAdmissionServiceImpl(ClinicalEncounterRepository encounterRepository,
                                         InpatientRecordRepository inpatientRepository,
                                         DepartmentRepository departmentRepository,
                                         MedicalStaffRepository medicalStaffRepository,
                                         Icd10DiagnosisRepository diagnosisRepository,
                                         ParaclinicalOrderRepository paraclinicalOrderRepository,
                                         PrescriptionRepository prescriptionRepository,
                                         EncounterAccessPolicy accessPolicy,
                                         CodeGenerator codeGenerator,
                                         AccountAuditRecorder audit,
                                         Clock clock,
                                         PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.inpatientRepository = inpatientRepository;
        this.departmentRepository = departmentRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.diagnosisRepository = diagnosisRepository;
        this.paraclinicalOrderRepository = paraclinicalOrderRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.accessPolicy = accessPolicy;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
    }

    @Override
    public Idempotent<AdmissionResponse> admit(String encounterId, AdmitPatientRequest request,
                                               String idempotencyKey, String actorUserId) {
        requireWellFormedKey(idempotencyKey);
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        String fingerprint = fingerprintOf(encounterId, request);
        try {
            // A retry is answered before anything is checked again, and without taking a code or a lock.
            Optional<Idempotent<AdmissionResponse>> earlier = readTransaction.execute(
                    status -> replayOfEarlierRequest(encounterId, staffId, idempotencyKey, fingerprint));
            if (earlier.isPresent()) {
                return earlier.get();
            }
            return writeTransaction.execute(transaction -> admitUnderLock(transaction, encounterId, request,
                    idempotencyKey, fingerprint, staffId, actorUserId));
        } catch (DataIntegrityViolationException violation) {
            // Two requests passed the check for an open record together; the unique index refused the second.
            AppException refusal = refusalForConstraint(violation);
            recordRefusal(actorUserId, encounterId, refusal);
            throw refusal;
        } catch (AppException refusal) {
            recordRefusal(actorUserId, encounterId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the lock, the checks, the new record, the closed visit and their trace. */
    private Idempotent<AdmissionResponse> admitUnderLock(TransactionStatus transaction, String encounterId,
                                                         AdmitPatientRequest request, String idempotencyKey,
                                                         String fingerprint, String staffId, String actorUserId) {
        // The code comes first: drawing it clears the persistence context, which would detach anything loaded
        // before. A refused request rolls its number back with the transaction.
        String inpatientId = codeGenerator.next(InpatientConstants.ADMISSION_CODE_PREFIX);
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));

        // The same request may have been running at the same time: this one waited for the lock, so look again.
        Optional<Idempotent<AdmissionResponse>> concurrent =
                replayOfEarlierRequest(encounterId, staffId, idempotencyKey, fingerprint);
        if (concurrent.isPresent()) {
            transaction.setRollbackOnly();
            return concurrent.get();
        }

        requireExaminingDoctor(staffId, encounter);
        requireVisitInProgress(encounter);
        requireExaminationRecorded(encounter);
        requireNoOpenWork(encounterId);
        HealthRecord healthRecord = encounter.getHealthRecord();
        requireNoOpenAdmission(healthRecord);
        Department department = requireTreatmentDepartment(request.treatmentDepartmentCode());
        MedicalStaff attendingDoctor = requireAttendingDoctor(request.attendingDoctorId(), department);
        Icd10Diagnosis diagnosis = requireActiveDiagnosis(request.icd10Code());
        requireHealthRecordUnlocked(healthRecord);

        Instant now = clock.instant();
        InpatientRecord admission = inpatientRepository.saveAndFlush(InpatientRecord.builder()
                .inpatientId(inpatientId)
                .healthRecord(healthRecord)
                .admissionDateTime(now)
                .admittingDepartment(department)
                .admissionDiagnosis(request.admissionDiagnosis())
                .status(InpatientStatus.INITIALIZED.name())
                .attendingDoctor(attendingDoctor)
                .icd10Diagnosis(diagnosis)
                .sourceEncounterId(encounterId)
                .idempotencyKey(idempotencyKey)
                .requestFingerprint(fingerprint)
                .createdAt(now)
                .updatedAt(now)
                .build());
        closeVisit(encounter, admission, department, staffId, now);
        recordAdmission(actorUserId, admission, department, attendingDoctor, encounterId);
        return Idempotent.fresh(InpatientMapper.toAdmissionResponse(admission, encounter));
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    /** A key must be sent, and must have the shape every idempotent operation of the system accepts. */
    private static void requireWellFormedKey(String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY_FORMAT.matcher(idempotencyKey).matches()) {
            throw new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
    }

    /**
     * The record an earlier request with this key created for the visit, as a replay; empty when the visit was not
     * admitted with this key. Only the doctor of the visit is answered, and the same key with another content is
     * refused. Must run inside a transaction.
     */
    private Optional<Idempotent<AdmissionResponse>> replayOfEarlierRequest(String encounterId, String staffId,
                                                                           String idempotencyKey,
                                                                           String fingerprint) {
        return inpatientRepository.findBySourceEncounterId(encounterId)
                .filter(admission -> idempotencyKey.equals(admission.getIdempotencyKey()))
                .map(admission -> {
                    ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                            .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
                    if (!accessPolicy.isDoctorOfEncounter(staffId, encounter)) {
                        throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
                    }
                    if (!fingerprint.equals(admission.getRequestFingerprint())) {
                        throw new AppException(InpatientErrorCode.ADMISSION_KEY_REUSED);
                    }
                    return Idempotent.replay(InpatientMapper.toAdmissionResponse(admission, encounter));
                });
    }

    /** SHA-256 of what the request asks for. Each part is written with its length, so no two requests read alike. */
    private static String fingerprintOf(String encounterId, AdmitPatientRequest request) {
        StringBuilder content = new StringBuilder();
        for (String part : new String[]{InpatientConstants.FINGERPRINT_OPERATION, encounterId,
                request.treatmentDepartmentCode(), request.attendingDoctorId(), request.icd10Code(),
                request.admissionDiagnosis()}) {
            content.append(part == null ? "-" : part.length() + ":" + part);
        }
        return SecretTokenUtil.sha256Hex(content.toString());
    }

    // ------------------------------------------------------------------
    // The checks, in the order the answer is decided
    // ------------------------------------------------------------------

    /** A visit that no doctor has called in yet has no examining doctor, so nobody may close it. */
    private void requireExaminingDoctor(String staffId, ClinicalEncounter encounter) {
        if (!accessPolicy.isDoctorOfEncounter(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
    }

    /** Only a visit in progress and not yet locked can be closed by an admission. */
    private static void requireVisitInProgress(ClinicalEncounter encounter) {
        boolean inProgress = EncounterStatus.IN_PROGRESS.is(encounter.getStatus());
        if (!inProgress || Boolean.TRUE.equals(encounter.getIsLocked())) {
            throw new AppException(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS);
        }
    }

    /** A visit is never closed without its symptoms and its final diagnosis, whatever closes it. */
    private static void requireExaminationRecorded(ClinicalEncounter encounter) {
        String symptoms = encounter.getClinicalSymptoms();
        if (symptoms == null || symptoms.isBlank()) {
            throw new AppException(ClinicalErrorCode.SYMPTOMS_REQUIRED);
        }
        if (encounter.getFinalDiagnosis() == null) {
            throw new AppException(ClinicalErrorCode.DIAGNOSIS_REQUIRED);
        }
    }

    /** No test may still wait for its results and no prescription may still be a draft. */
    private void requireNoOpenWork(String encounterId) {
        if (paraclinicalOrderRepository.existsUnfinishedByEncounterId(encounterId)) {
            throw new AppException(ClinicalErrorCode.PARACLINICAL_NOT_COMPLETED);
        }
        if (prescriptionRepository.existsByEncounterAndStatus(encounterId, ClinicalConstants.PRESCRIPTION_DRAFT)) {
            throw new AppException(ClinicalErrorCode.PRESCRIPTION_DRAFT_PENDING);
        }
    }

    private void requireNoOpenAdmission(HealthRecord healthRecord) {
        if (inpatientRepository.existsByHealthRecordAndStatusIn(
                healthRecord.getRecordId(), InpatientConstants.OPEN_STATUSES)) {
            throw new AppException(InpatientErrorCode.ACTIVE_ADMISSION_EXISTS);
        }
    }

    private Department requireTreatmentDepartment(String departmentCode) {
        return departmentRepository.findById(departmentCode)
                .filter(department -> Boolean.TRUE.equals(department.getIsActive()))
                .filter(department -> InpatientConstants.TREATMENT_DEPARTMENT_TYPE.equals(department.getDepartmentType()))
                .orElseThrow(() -> new AppException(InpatientErrorCode.TREATMENT_DEPARTMENT_INVALID));
    }

    private MedicalStaff requireAttendingDoctor(String doctorId, Department department) {
        if (!medicalStaffRepository.isActiveDoctorOfDepartment(doctorId, department.getDepartmentCode())) {
            throw new AppException(InpatientErrorCode.ATTENDING_DOCTOR_INVALID);
        }
        return medicalStaffRepository.getReferenceById(doctorId);
    }

    private Icd10Diagnosis requireActiveDiagnosis(String icd10Code) {
        return diagnosisRepository.findById(icd10Code)
                .filter(diagnosis -> Boolean.TRUE.equals(diagnosis.getIsActive()))
                .orElseThrow(() -> new AppException(ClinicalErrorCode.INVALID_ICD10_CODE));
    }

    private static void requireHealthRecordUnlocked(HealthRecord healthRecord) {
        if (InpatientConstants.LOCKED_HEALTH_RECORD_STATUS.equals(healthRecord.getStatus())) {
            throw new AppException(InpatientErrorCode.HEALTH_RECORD_LOCKED);
        }
    }

    // ------------------------------------------------------------------
    // The writes and their trace
    // ------------------------------------------------------------------

    /** Signs the visit off and locks it exactly as a sign-off does, with a conclusion the system writes. */
    private void closeVisit(ClinicalEncounter encounter, InpatientRecord admission, Department department,
                            String staffId, Instant now) {
        encounter.setTreatmentConclusion(InpatientConstants.ADMISSION_CONCLUSION_TEMPLATE.formatted(
                admission.getInpatientId(), department.getDepartmentName()));
        encounter.setDisposition(EncounterDisposition.INPATIENT_ADMISSION.name());
        encounter.setStatus(EncounterStatus.COMPLETED.name());
        encounter.setIsLocked(true);
        encounter.setCompletionTime(now);
        encounter.setLockedAt(now);
        encounter.setLockedBy(medicalStaffRepository.getReferenceById(staffId));
    }

    /** Only states and codes are recorded, never the diagnosis: the trail is not a second medical record. */
    private void recordAdmission(String actorUserId, InpatientRecord admission, Department department,
                                 MedicalStaff attendingDoctor, String encounterId) {
        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_INPATIENT,
                admission.getInpatientId(), AuditJson.object()
                        .change("status", null, InpatientStatus.INITIALIZED.name())
                        .put("departmentCode", department.getDepartmentCode())
                        .put("attendingDoctorId", attendingDoctor.getStaffId())
                        .put("sourceEncounterId", encounterId)
                        .build());
        audit.record(actorUserId, AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object()
                        .change("status", EncounterStatus.IN_PROGRESS.name(), EncounterStatus.COMPLETED.name())
                        .change("locked", "false", "true")
                        .build());
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    /** The refusal a database constraint stands for; any other violation is a fault and is rethrown unchanged. */
    private static AppException refusalForConstraint(DataIntegrityViolationException violation) {
        for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(InpatientConstants.UNIQUE_OPEN_ADMISSION)) {
                return new AppException(InpatientErrorCode.ACTIVE_ADMISSION_EXISTS);
            }
        }
        throw violation;
    }

    /** Keeps a trace of a refused request (in its own short transaction); the reason is the error code. */
    private void recordRefusal(String actorUserId, String encounterId, AppException refusal) {
        String target = encounterId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? encounterId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : encounterId;
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_INPATIENT, target,
                AuditJson.object().put("reason", refusal.getCode()).build());
    }
}
