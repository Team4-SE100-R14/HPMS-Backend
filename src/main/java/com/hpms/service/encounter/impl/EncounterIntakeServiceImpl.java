package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.AcuityCategory;
import com.hpms.enums.EncounterStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.QueueCounterRepository;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterIntakeService;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;

/**
 * Registers the visit, its queue number and its audit entry in one transaction. The transaction is opened here with a
 * {@link TransactionTemplate} instead of {@code @Transactional} for two reasons: a busy database is retried and each
 * attempt needs a fresh transaction, and the screens of the department are told only after the commit, so that a
 * message can never announce a visit that was rolled back.
 */
@Service
public class EncounterIntakeServiceImpl implements EncounterIntakeService {

    private static final Logger log = LoggerFactory.getLogger(EncounterIntakeServiceImpl.class);

    private final PatientRepository patientRepository;
    private final HealthRecordRepository healthRecordRepository;
    private final DepartmentRepository departmentRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final CodeGenerator codeGenerator;
    private final QueueCounterRepository queueCounters;
    private final AccountAuditRecorder audit;
    private final EncounterQueueNotifier notifier;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterIntakeServiceImpl(PatientRepository patientRepository,
                                      HealthRecordRepository healthRecordRepository,
                                      DepartmentRepository departmentRepository,
                                      ClinicalEncounterRepository encounterRepository,
                                      CodeGenerator codeGenerator,
                                      QueueCounterRepository queueCounters,
                                      AccountAuditRecorder audit,
                                      EncounterQueueNotifier notifier,
                                      Clock clock,
                                      PlatformTransactionManager transactionManager) {
        this.patientRepository = patientRepository;
        this.healthRecordRepository = healthRecordRepository;
        this.departmentRepository = departmentRepository;
        this.encounterRepository = encounterRepository;
        this.codeGenerator = codeGenerator;
        this.queueCounters = queueCounters;
        this.audit = audit;
        this.notifier = notifier;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public EncounterQueuedResponse register(CreateEncounterRequest request, String actorUserId) {
        AcuityCategory acuity = AcuityCategory.valueOf(request.acuityCategory());

        for (int attempt = 1; attempt <= EncounterConstants.MAX_QUEUE_ATTEMPTS; attempt++) {
            try {
                Registered registered = transaction.execute(status -> registerOnce(request, acuity, actorUserId));
                return announce(registered);
            } catch (DataIntegrityViolationException e) {
                // A unique index refused the row. The failed transaction is gone, so look at what exists now.
                if (hasOpenEncounter(request.patientId())) {
                    throw new AppException(EncounterErrorCode.OPEN_ENCOUNTER_EXISTS, e);
                }
                log.warn("Encounter reception attempt {} of {} lost a race on the queue number", attempt,
                        EncounterConstants.MAX_QUEUE_ATTEMPTS);
            } catch (TransientDataAccessException e) {
                log.warn("Encounter reception attempt {} of {} failed on a busy database: {}", attempt,
                        EncounterConstants.MAX_QUEUE_ATTEMPTS, e.getClass().getSimpleName());
            }
        }
        throw new AppException(EncounterErrorCode.QUEUE_BUSY);
    }

    private Registered registerOnce(CreateEncounterRequest request, AcuityCategory acuity, String actorUserId) {
        Patient patient = patientRepository.findById(request.patientId())
                .orElseThrow(() -> new AppException(PatientErrorCode.PATIENT_NOT_FOUND));
        HealthRecord healthRecord = healthRecordRepository.findByPatient_PatientId(patient.getPatientId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.HEALTH_RECORD_MISSING));
        if (hasOpenEncounter(patient.getPatientId())) {
            throw new AppException(EncounterErrorCode.OPEN_ENCOUNTER_EXISTS);
        }
        Department department = departmentRepository.findById(acuity.departmentCode())
                .filter(found -> Boolean.TRUE.equals(found.getIsActive()))
                .orElseThrow(() -> new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_UNAVAILABLE));

        Instant now = clock.instant();
        LocalDate day = now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        int queueNumber = queueCounters.next(department.getDepartmentCode(), day);
        String encounterId = codeGenerator.next(EncounterConstants.ENCOUNTER_CODE_PREFIX);

        encounterRepository.saveAndFlush(ClinicalEncounter.builder()
                .encounterId(encounterId)
                .patient(patient)
                .healthRecord(healthRecord)
                .department(department)
                .chiefComplaint(request.chiefComplaint())
                .acuityCategory(acuity.name())
                .priorityLevel(acuity.priorityLevel())
                .queueNumber(queueNumber)
                .queueDate(day)
                .status(EncounterStatus.WAITING.name())
                .examDateTime(now)
                .createdAt(now)
                .build());

        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object()
                        .put("patientId", patient.getPatientId())
                        .put("departmentCode", department.getDepartmentCode())
                        .put("acuityCategory", acuity.name())
                        .put("queueNumber", String.valueOf(queueNumber))
                        .build());
        log.info("Encounter {} registered for patient {} in department {} as number {} by user ID: {}",
                encounterId, patient.getPatientId(), department.getDepartmentCode(), queueNumber, actorUserId);

        // the same line the queue listing shows, so a screen can add it to its list as it is
        QueueItemResponse item = new QueueItemResponse(encounterId, patient.getPatientId(), patient.getFullName(),
                Period.between(patient.getDateOfBirth(), day).getYears(), patient.getGender(),
                request.chiefComplaint(), acuity.priorityLevel(), queueNumber, day, department.getDepartmentCode(),
                EncounterStatus.WAITING.name(), now, false);
        return new Registered(item, department.getDepartmentName(), acuity.name());
    }

    private boolean hasOpenEncounter(String patientId) {
        return encounterRepository.existsByPatient_PatientIdAndStatusIn(patientId, EncounterStatus.openNames());
    }

    /** Tells the department after the commit; a failure is reported to the receptionist, the visit stays. */
    private EncounterQueuedResponse announce(Registered registered) {
        QueueItemResponse item = registered.item();
        boolean notifyFailed = false;
        try {
            notifier.queued(item);
        } catch (RuntimeException e) {
            notifyFailed = true;
            log.warn("The screens of department {} could not be told about encounter {}: {}",
                    item.departmentCode(), item.encounterId(), e.getMessage());
        }
        return new EncounterQueuedResponse(item.encounterId(), item.patientId(), item.departmentCode(),
                registered.departmentName(), registered.acuityCategory(), item.priorityLevel(), item.queueNumber(),
                item.status(), item.createdAt(), notifyFailed);
    }

    /** What the transaction produced, handed to the code that runs after the commit. */
    private record Registered(QueueItemResponse item, String departmentName, String acuityCategory) {
    }
}
