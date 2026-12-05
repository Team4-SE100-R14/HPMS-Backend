package com.hpms.service.inpatient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.enums.BedStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.mapper.BedMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.repository.inpatient.BedUsageHistoryRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.inpatient.BedEventPublisher;
import com.hpms.service.inpatient.BedReadinessService;
import com.hpms.service.inpatient.BedStatusChanger;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Confirms that a bed is clean and ready again. The bed is locked, so two nurses confirming the same bed are served
 * one after the other: the second finds it free already and is refused with 409.
 */
@Service
public class BedReadinessServiceImpl implements BedReadinessService {

    private final BedRepository bedRepository;
    private final BedUsageHistoryRepository usageRepository;
    private final BedStatusChanger statusChanger;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final BedEventPublisher bedEvents;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate writeTransaction;

    public BedReadinessServiceImpl(BedRepository bedRepository, BedUsageHistoryRepository usageRepository,
                                   BedStatusChanger statusChanger, MedicalStaffRepository medicalStaffRepository,
                                   EncounterAccessPolicy accessPolicy, BedEventPublisher bedEvents,
                                   AccountAuditRecorder audit, Clock clock,
                                   PlatformTransactionManager transactionManager) {
        this.bedRepository = bedRepository;
        this.usageRepository = usageRepository;
        this.statusChanger = statusChanger;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.bedEvents = bedEvents;
        this.audit = audit;
        this.clock = clock;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public BedDetailResponse markReady(Caller caller, String bedId) {
        try {
            return writeTransaction.execute(transaction -> ready(caller, bedId));
        } catch (AppException refusal) {
            recordRefusal(caller.userId(), bedId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the lock, the checks, the new status with its history and the trace. */
    private BedDetailResponse ready(Caller caller, String bedId) {
        Bed bed = bedRepository.findByIdForUpdate(bedId)
                .orElseThrow(() -> new AppException(InpatientErrorCode.BED_NOT_FOUND));
        requireWorksInDepartmentOf(caller, bed);
        requireUnderMaintenanceAndEmpty(bed);

        Instant now = clock.instant();
        String staffId = accessPolicy.staffIdOf(caller.userId()).orElse(null);
        MedicalStaff confirmer = staffId == null ? null : medicalStaffRepository.getReferenceById(staffId);
        String previousStatus = bed.getBedStatus();
        statusChanger.change(bed, BedStatus.AVAILABLE, now, confirmer, InpatientConstants.BED_READY_REASON);
        bedRepository.flush();

        audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_BED_BOARD, bed.getBedId(),
                AuditJson.object()
                        .put("departmentCode", bed.getDepartment().getDepartmentCode())
                        .put("oldStatus", previousStatus)
                        .put("newStatus", BedStatus.AVAILABLE.name())
                        .put("confirmedBy", staffId)
                        .build());
        bedEvents.bedChanged(bed.getBedId());
        BedRow row = bedRepository.findBedRow(bed.getBedId(), InpatientConstants.BED_OCCUPANT_STATUS).orElseThrow();
        return BedMapper.toDetail(row, List.of(), now);
    }

    /** A bed of another department is not told apart from one that does not exist. */
    private static void requireWorksInDepartmentOf(Caller caller, Bed bed) {
        Collection<String> departments = caller.departmentCodes();
        if (departments == null || !departments.contains(bed.getDepartment().getDepartmentCode())) {
            throw new AppException(InpatientErrorCode.BED_NOT_FOUND);
        }
    }

    /** Only a bed under maintenance, or waiting for disinfection, with nobody in it, can be made ready. */
    private void requireUnderMaintenanceAndEmpty(Bed bed) {
        boolean cleaning = BedStatus.MAINTENANCE.name().equals(bed.getBedStatus())
                || BedStatus.PENDING_DISINFECTION.name().equals(bed.getBedStatus());
        if (!cleaning || usageRepository.existsOpenByBed(bed.getBedId())) {
            throw new AppException(InpatientErrorCode.BED_NOT_IN_MAINTENANCE);
        }
    }

    /** Keeps a trace of a refused request (in its own short transaction); the reason is the error code. */
    private void recordRefusal(String actorUserId, String bedId, AppException refusal) {
        String target = bedId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? bedId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : bedId;
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_BED_BOARD, target,
                AuditJson.object().put("reason", refusal.getCode()).build());
    }
}
