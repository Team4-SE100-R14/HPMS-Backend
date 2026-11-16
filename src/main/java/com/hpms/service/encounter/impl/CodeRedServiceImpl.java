package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.dto.request.encounter.CodeRedRequest;
import com.hpms.dto.response.encounter.CodeRedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.AcuityCategory;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.QueueCounterRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.CodeRedService;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.service.encounter.TemporaryPatientCreator;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.ratelimit.AttemptLimiter;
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

/**
 * Like the ordinary reception, the visit is written in a transaction opened here, so that a busy database can be
 * retried with a fresh transaction and the screens are told only after the commit.
 */
@Service
public class CodeRedServiceImpl implements CodeRedService {

    private static final Logger log = LoggerFactory.getLogger(CodeRedServiceImpl.class);

    private final DepartmentRepository departmentRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final QueueCounterRepository queueCounters;
    private final CodeGenerator codeGenerator;
    private final TemporaryPatientCreator patientCreator;
    private final AccountAuditRecorder audit;
    private final EncounterQueueNotifier notifier;
    private final AttemptLimiter limiter;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public CodeRedServiceImpl(DepartmentRepository departmentRepository,
                              ClinicalEncounterRepository encounterRepository,
                              QueueCounterRepository queueCounters,
                              CodeGenerator codeGenerator,
                              TemporaryPatientCreator patientCreator,
                              AccountAuditRecorder audit,
                              EncounterQueueNotifier notifier,
                              AttemptLimiter limiter,
                              Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.departmentRepository = departmentRepository;
        this.encounterRepository = encounterRepository;
        this.queueCounters = queueCounters;
        this.codeGenerator = codeGenerator;
        this.patientCreator = patientCreator;
        this.audit = audit;
        this.notifier = notifier;
        this.limiter = limiter;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public CodeRedResponse activate(CodeRedRequest request, QueueViewer starter) {
        requireMayStart(starter);
        if (!limiter.tryAcquire("code-red:" + starter.userId(), EncounterConstants.CODE_RED_MAX_PER_WINDOW,
                EncounterConstants.CODE_RED_WINDOW)) {
            log.warn("Too many Code Red visits started by user ID: {}", starter.userId());
            throw new AppException(EncounterErrorCode.CODE_RED_RATE_LIMITED);
        }

        for (int attempt = 1; attempt <= EncounterConstants.MAX_QUEUE_ATTEMPTS; attempt++) {
            try {
                Started started = transaction.execute(status -> startOnce(request, starter.userId()));
                return announce(started);
            } catch (DataIntegrityViolationException e) {
                // The patient is new, so the only thing that can collide is the queue number of a parallel visit.
                log.warn("Code Red attempt {} of {} lost a race on the queue number", attempt,
                        EncounterConstants.MAX_QUEUE_ATTEMPTS);
            } catch (TransientDataAccessException e) {
                log.warn("Code Red attempt {} of {} failed on a busy database: {}", attempt,
                        EncounterConstants.MAX_QUEUE_ATTEMPTS, e.getClass().getSimpleName());
            }
        }
        throw new AppException(EncounterErrorCode.QUEUE_BUSY);
    }

    private static void requireMayStart(QueueViewer starter) {
        boolean receptionist = Role.RECEPTIONIST.is(starter.role());
        boolean emergencyNurse = Role.NURSE.is(starter.role()) && starter.departmentIds() != null
                && starter.departmentIds().contains(EncounterConstants.DEPARTMENT_EMERGENCY);
        if (!receptionist && !emergencyNurse) {
            throw new AppException(EncounterErrorCode.CODE_RED_FORBIDDEN);
        }
    }

    private Started startOnce(CodeRedRequest request, String actorUserId) {
        Department department = departmentRepository.findById(EncounterConstants.DEPARTMENT_EMERGENCY)
                .filter(found -> Boolean.TRUE.equals(found.getIsActive()))
                .orElseThrow(() -> new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_UNAVAILABLE));

        HealthRecord healthRecord = patientCreator.create();
        Patient patient = healthRecord.getPatient();

        Instant now = clock.instant();
        LocalDate day = now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        int queueNumber = queueCounters.next(department.getDepartmentCode(), day);
        String encounterId = codeGenerator.next(EncounterConstants.ENCOUNTER_CODE_PREFIX);

        encounterRepository.saveAndFlush(ClinicalEncounter.builder()
                .encounterId(encounterId)
                .patient(patient)
                .healthRecord(healthRecord)
                .department(department)
                .chiefComplaint(request.patientCondition())
                .acuityCategory(AcuityCategory.EMERGENCY.name())
                .priorityLevel(AcuityCategory.EMERGENCY.priorityLevel())
                .queueNumber(queueNumber)
                .queueDate(day)
                .isCodeRed(true)
                .status(EncounterStatus.WAITING.name())
                .examDateTime(now)
                .createdAt(now)
                .build());

        // the condition is medical data and stays out of the audit trail, as the reason of an ordinary visit does
        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object()
                        .put("patientId", patient.getPatientId())
                        .put("departmentCode", department.getDepartmentCode())
                        .put("acuityCategory", AcuityCategory.EMERGENCY.name())
                        .put("queueNumber", String.valueOf(queueNumber))
                        .put("codeRed", true)
                        .put("temporaryPatient", true)
                        .build());
        log.info("Code Red visit {} started for temporary patient {} as number {} by user ID: {}",
                encounterId, patient.getPatientId(), queueNumber, actorUserId);

        QueueItemResponse item = new QueueItemResponse(encounterId, patient.getPatientId(), patient.getFullName(),
                null, null, request.patientCondition(), AcuityCategory.EMERGENCY.priorityLevel(), queueNumber, day,
                department.getDepartmentCode(), EncounterStatus.WAITING.name(), now, true);
        return new Started(item);
    }

    /** Tells the department after the commit; a failure is reported to the caller, the visit stays. */
    private CodeRedResponse announce(Started started) {
        QueueItemResponse item = started.item();
        boolean notifyFailed = false;
        try {
            notifier.queued(item);
        } catch (RuntimeException e) {
            notifyFailed = true;
            log.warn("The screens of department {} could not be told about Code Red visit {}: {}",
                    item.departmentCode(), item.encounterId(), e.getMessage());
        }
        return new CodeRedResponse(item.encounterId(), item.patientId(), item.patientName(), item.chiefComplaint(),
                item.departmentCode(), item.queueNumber(), item.priorityLevel(), item.status(), item.createdAt(),
                notifyFailed);
    }

    private record Started(QueueItemResponse item) {
    }
}
