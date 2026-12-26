package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedUsageHistory;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.enums.BedStatus;
import com.hpms.enums.InpatientStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedUsageHistoryRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.inpatient.BedEventPublisher;
import com.hpms.service.inpatient.BedStatusChanger;
import com.hpms.service.inpatient.BedTransferService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Moves a patient under treatment to another free bed of the same department.
 *
 * <p><b>Locks.</b> The record first, then both beds in ascending order of their ids, then the open stay. Two
 * transfers that swap the same two beds ask for the locks in the same order, so they wait for each other instead of
 * deadlocking; the second finds the beds changed and is refused with 409.
 *
 * <p><b>One transaction.</b> The old stay is ended, the new one begins, both beds change and the record points to the
 * new bed together or not at all, so the patient is never left without a bed, nor in two. The boards of the ward are
 * told of both beds after the commit.
 */
@Service
public class BedTransferServiceImpl implements BedTransferService {

    private final InpatientRecordRepository inpatientRepository;
    private final BedRepository bedRepository;
    private final BedUsageHistoryRepository usageRepository;
    private final BedStatusChanger statusChanger;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final BedEventPublisher bedEvents;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate writeTransaction;

    public BedTransferServiceImpl(InpatientRecordRepository inpatientRepository, BedRepository bedRepository,
                                  BedUsageHistoryRepository usageRepository, BedStatusChanger statusChanger,
                                  MedicalStaffRepository medicalStaffRepository,
                                  EncounterAccessPolicy accessPolicy, BedEventPublisher bedEvents,
                                  AccountAuditRecorder audit, Clock clock,
                                  PlatformTransactionManager transactionManager) {
        this.inpatientRepository = inpatientRepository;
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
    public Idempotent<BedDetailResponse> transferBed(Caller caller, String inpatientId, String expectedSourceBedId,
                                                     String targetBedId, String reason) {
        String normalizedSource = (expectedSourceBedId == null || expectedSourceBedId.isBlank())
                ? null
                : expectedSourceBedId.strip();
        try {
            return writeTransaction.execute(
                    transaction -> transfer(caller, inpatientId, normalizedSource, targetBedId, reason));
        } catch (DataIntegrityViolationException violation) {
            // Past the locks only the unique indexes can still refuse: another request got the bed or the patient.
            AppException refusal = new AppException(InpatientErrorCode.BED_NOT_AVAILABLE);
            InpatientBedSupport.recordRefusal(audit, caller.userId(), AuditConstants.ACTION_UPDATE,
                    AuditConstants.ENTITY_BED_ALLOCATION, inpatientId, refusal);
            throw refusal;
        } catch (AppException refusal) {
            InpatientBedSupport.recordRefusal(audit, caller.userId(), AuditConstants.ACTION_UPDATE,
                    AuditConstants.ENTITY_BED_ALLOCATION, inpatientId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the locks, the checks, both stays, both beds, the record and their trace. */
    private Idempotent<BedDetailResponse> transfer(Caller caller, String inpatientId, String expectedSourceBedId,
                                                   String targetBedId, String reason) {
        InpatientRecord record = inpatientRepository.findByIdForUpdate(inpatientId)
                .orElseThrow(() -> new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND));
        InpatientBedSupport.requireWorksInTreatingDepartment(caller, record);
        String staffId = accessPolicy.staffIdOf(caller.userId()).orElse(null);

        if (alreadyMovedBy(staffId, record, expectedSourceBedId, targetBedId)) {
            return Idempotent.replay(InpatientBedSupport.detailOf(bedRepository, targetBedId, clock.instant()));
        }
        requireUnderTreatment(record);
        Bed source = record.getCurrentBed();
        if (source == null) {
            throw new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED);
        }
        if (expectedSourceBedId != null && !source.getBedId().equals(expectedSourceBedId)) {
            throw new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED);
        }
        if (source.getBedId().equals(targetBedId)) {
            throw new AppException(InpatientErrorCode.TRANSFER_TO_SAME_BED);
        }
        Bed[] beds = lockBeds(source.getBedId(), targetBedId);
        Bed lockedSource = beds[0];
        Bed target = beds[1];
        BedUsageHistory oldStay = usageRepository.findOpenByInpatientForUpdate(inpatientId)
                .filter(stay -> stay.getBed().getBedId().equals(lockedSource.getBedId()))
                .orElseThrow(() -> new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED));
        if (!BedStatus.OCCUPIED.name().equals(lockedSource.getBedStatus())) {
            throw new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED);
        }
        InpatientBedSupport.requireBedOfTreatingDepartment(record, target);
        InpatientBedSupport.requireFree(target);

        Instant now = clock.instant();
        MedicalStaff mover = staffId == null ? null : medicalStaffRepository.getReferenceById(staffId);
        oldStay.setEndTime(now);
        oldStay.setReleaseReason(InpatientConstants.BED_TRANSFER_RELEASE_REASON);
        oldStay.setTransferReason(reason);
        oldStay.setReleasedBy(mover);
        usageRepository.flush();
        String newStayId = InpatientConstants.BED_USAGE_ID_PREFIX + UUID.randomUUID();
        usageRepository.save(BedUsageHistory.builder()
                .historyId(newStayId)
                .inpatientRecord(record)
                .bed(target)
                .startTime(now)
                .assignedBy(mover)
                .createdAt(now)
                .build());
        statusChanger.change(lockedSource, BedStatus.MAINTENANCE, now, mover, InpatientConstants.BED_RELEASED_REASON);
        statusChanger.change(target, BedStatus.OCCUPIED, now, mover, InpatientConstants.BED_ALLOCATION_REASON);
        record.setCurrentBed(target);
        record.setUpdatedAt(now);
        inpatientRepository.flush();

        recordTransfer(caller.userId(), newStayId, record, lockedSource, target, staffId);
        bedEvents.bedChanged(lockedSource.getBedId());
        bedEvents.bedChanged(target.getBedId());
        return Idempotent.fresh(InpatientBedSupport.detailOf(bedRepository, target.getBedId(), now));
    }

    /**
     * Locks the two beds one after the other in ascending order of their ids, whichever is the source, and returns
     * them as source and target. A target that does not exist is refused here.
     */
    private Bed[] lockBeds(String sourceBedId, String targetBedId) {
        boolean sourceFirst = sourceBedId.compareTo(targetBedId) < 0;
        Bed first = bedRepository.findByIdForUpdate(sourceFirst ? sourceBedId : targetBedId).orElse(null);
        Bed second = bedRepository.findByIdForUpdate(sourceFirst ? targetBedId : sourceBedId).orElse(null);
        Bed source = sourceFirst ? first : second;
        Bed target = sourceFirst ? second : first;
        if (target == null) {
            throw new AppException(InpatientErrorCode.BED_NOT_FOUND);
        }
        if (source == null) {
            throw new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED);
        }
        return new Bed[]{source, target};
    }

    /** The same person asking again for the bed the patient was moved to: nothing is done, nothing is traced. */
    private boolean alreadyMovedBy(String staffId, InpatientRecord record, String expectedSourceBedId,
                                   String targetBedId) {
        if (staffId == null || record.getCurrentBed() == null
                || !record.getCurrentBed().getBedId().equals(targetBedId)
                || !InpatientStatus.UNDER_TREATMENT.name().equals(record.getStatus())) {
            return false;
        }
        return usageRepository.findOpenByInpatient(record.getInpatientId())
                .map(stay -> stay.getAssignedBy() != null && staffId.equals(stay.getAssignedBy().getStaffId())
                        && stay.getBed().getBedId().equals(targetBedId)
                        && closedByTransfer(record.getInpatientId(), expectedSourceBedId))
                .orElse(false);
    }

    /** Whether the stay before the open one ended in a change of bed (matching the expected source when supplied). */
    private boolean closedByTransfer(String inpatientId, String expectedSourceBedId) {
        if (expectedSourceBedId != null) {
            return usageRepository.existsTransferEndedFromBed(
                    inpatientId, expectedSourceBedId, InpatientConstants.BED_TRANSFER_RELEASE_REASON);
        }
        return usageRepository.existsTransferEndedByInpatient(inpatientId, InpatientConstants.BED_TRANSFER_RELEASE_REASON);
    }

    // ------------------------------------------------------------------
    // Who may, and in which state
    // ------------------------------------------------------------------

    /** Only a patient who lies in a bed is moved. */
    private static void requireUnderTreatment(InpatientRecord record) {
        if (!InpatientStatus.UNDER_TREATMENT.name().equals(record.getStatus())) {
            throw new AppException(InpatientErrorCode.INPATIENT_NOT_UNDER_TREATMENT);
        }
    }

    // ------------------------------------------------------------------
    // Trace
    // ------------------------------------------------------------------

    /** Only codes are recorded, never the name of the patient nor the free text of the reason. */
    private void recordTransfer(String actorUserId, String newStayId, InpatientRecord record, Bed source, Bed target,
                                String staffId) {
        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_BED_ALLOCATION, newStayId,
                AuditJson.object()
                        .put("inpatientId", record.getInpatientId())
                        .put("fromBedId", source.getBedId())
                        .put("toBedId", target.getBedId())
                        .put("departmentCode", target.getDepartment().getDepartmentCode())
                        .put("movedBy", staffId)
                        .build());
    }
}
