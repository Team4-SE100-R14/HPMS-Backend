package com.hpms.service.encounter.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.response.encounter.CalledEncounterResponse;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterCallService;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/**
 * Calls a waiting patient in. The transaction is opened here with a {@link TransactionTemplate} so that the screens are
 * told only after the commit: a message can never announce a call that was rolled back, and a failure to tell them
 * never undoes the call.
 *
 * <p>Two doctors reaching for the same patient are settled by the write itself: the status is changed only where it is
 * still {@code WAITING}, so exactly one of them changes a row and the other changes none and is told the patient was
 * taken. A doctor examines one patient at a time: the call locks the doctor's own row first and then looks for a visit
 * of that doctor in progress, so two calls of the same doctor run one after the other and the second sees the first.
 */
@Service
public class EncounterCallServiceImpl implements EncounterCallService {

    private static final Logger log = LoggerFactory.getLogger(EncounterCallServiceImpl.class);

    private final ClinicalEncounterRepository encounterRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final EncounterQueueNotifier notifier;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterCallServiceImpl(ClinicalEncounterRepository encounterRepository,
                                    MedicalStaffRepository medicalStaffRepository,
                                    EncounterAccessPolicy accessPolicy,
                                    AccountAuditRecorder audit,
                                    EncounterQueueNotifier notifier,
                                    Clock clock,
                                    PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.notifier = notifier;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public CalledEncounterResponse callPatient(Caller caller, String encounterId) {
        String staffId = accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
        CalledEncounter called;
        try {
            called = transaction.execute(status -> callUnderLock(caller, encounterId, staffId));
        } catch (AppException refusal) {
            // the transaction is over; the refusal gets its own short one so that it is kept
            audit.recordRefusal(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_ENCOUNTER,
                    fitAuditTargetLength(encounterId), AuditJson.object().put("reason", refusal.getCode()).build());
            throw refusal;
        }
        return tellTheScreens(called);
    }

    private CalledEncounter callUnderLock(Caller caller, String encounterId, String staffId) {
        MedicalStaff doctor = medicalStaffRepository.findByIdForUpdate(staffId)
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));

        String departmentCode = encounter.getDepartment() == null ? null : encounter.getDepartment().getDepartmentCode();
        if (departmentCode == null || caller.departmentCodes() == null
                || !caller.departmentCodes().contains(departmentCode)) {
            throw new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN);
        }
        if (!EncounterStatus.WAITING.is(encounter.getStatus())) {
            throw new AppException(takenByAnotherDoctor(encounter, staffId)
                    ? EncounterErrorCode.ENCOUNTER_ALREADY_TAKEN : EncounterErrorCode.ENCOUNTER_NOT_WAITING);
        }
        if (encounterRepository.existsByDoctor_StaffIdAndStatus(staffId, EncounterStatus.IN_PROGRESS.name())) {
            throw new AppException(EncounterErrorCode.DOCTOR_ALREADY_EXAMINING);
        }

        Instant now = clock.instant();
        int changed = encounterRepository.startExamination(encounterId, doctor, now,
                EncounterStatus.WAITING.name(), EncounterStatus.IN_PROGRESS.name());
        if (changed == 0) {
            // another doctor's call changed the row after it was read above
            throw new AppException(EncounterErrorCode.ENCOUNTER_ALREADY_TAKEN);
        }

        // only states are recorded, never the clinical text
        audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object()
                        .change("status", EncounterStatus.WAITING.name(), EncounterStatus.IN_PROGRESS.name())
                        .put("doctorId", staffId)
                        .build());

        // the update cleared what was read, so the visit is read again as it is now
        ClinicalEncounter started = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        log.info("Encounter {} called in by doctor {} for queue number {}", encounterId, staffId,
                started.getQueueNumber());
        return new CalledEncounter(started.getEncounterId(), started.getPatient().getPatientId(), departmentCode,
                started.getQueueNumber(), staffId, doctor.getFullName(), now);
    }

    /** A visit that is under way with a doctor other than this one was taken by that doctor, not just not waiting. */
    private static boolean takenByAnotherDoctor(ClinicalEncounter encounter, String staffId) {
        boolean underWay = EncounterStatus.IN_PROGRESS.is(encounter.getStatus())
                || EncounterStatus.AWAITING_LAB.is(encounter.getStatus());
        return underWay && encounter.getDoctor() != null && !staffId.equals(encounter.getDoctor().getStaffId());
    }

    /** Tells the department after the commit; a failure is reported to the doctor, the call stays. */
    private CalledEncounterResponse tellTheScreens(CalledEncounter called) {
        boolean notifyFailed = false;
        try {
            notifier.notifyEncounterCalled(new EncounterCalledEvent(called.encounterId(), called.departmentCode(),
                    called.queueNumber(), called.doctorName(), called.startedAt()));
        } catch (RuntimeException e) {
            notifyFailed = true;
            log.warn("The screens of department {} could not be told that encounter {} was called in: {}",
                    called.departmentCode(), called.encounterId(), e.getMessage());
        }
        return new CalledEncounterResponse(called.encounterId(), EncounterStatus.IN_PROGRESS.name(),
                called.patientId(), called.departmentCode(), called.queueNumber(),
                new CalledEncounterResponse.Doctor(called.staffId(), called.doctorName()), called.startedAt(),
                notifyFailed);
    }

    /** An id the client sent is cut to what the audit column holds before it is recorded. */
    private static String fitAuditTargetLength(String id) {
        return id.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? id.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : id;
    }

    /** What the transaction produced, handed to the code that runs after the commit. */
    private record CalledEncounter(String encounterId, String patientId, String departmentCode, Integer queueNumber,
                                   String staffId, String doctorName, Instant startedAt) {
    }
}
