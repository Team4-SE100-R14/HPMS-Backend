package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedUsageHistory;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.enums.BedStatus;
import com.hpms.enums.InpatientStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.mapper.BedMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedUsageHistoryRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.inpatient.BedAllocationService;
import com.hpms.service.inpatient.BedEventPublisher;
import com.hpms.service.inpatient.BedStatusChanger;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Gives waiting patients their bed.
 *
 * <p><b>Locks.</b> The record is locked first and the bed second, always in this order, so two nurses working on
 * the same patient or on the same bed are served one after the other: the second one finds the patient already in a
 * bed, or the bed already taken, and is refused with 409. The unique indexes of the open stays are the last guard
 * when a request gets past the checks.
 *
 * <p><b>One transaction.</b> The stay, the bed, the record and the history of the bed are stored together or not at
 * all, so no bed is left taken without a patient, and no patient is left under treatment without a bed. The boards
 * are told after the commit.
 */
@Service
public class BedAllocationServiceImpl implements BedAllocationService {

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

    public BedAllocationServiceImpl(InpatientRecordRepository inpatientRepository, BedRepository bedRepository,
                                    BedUsageHistoryRepository usageRepository,
                                    BedStatusChanger statusChanger,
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
    @Transactional(readOnly = true)
    public List<BedCardResponse> listAvailableBeds(Caller caller, String inpatientId) {
        InpatientRecord record = inpatientRepository.findById(inpatientId).orElse(null);
        if (record == null || !InpatientBedSupport.worksInTreatingDepartment(caller, record)) {
            AppException refusal = new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND);
            InpatientBedSupport.recordRefusal(audit, caller.userId(), AuditConstants.ACTION_ADD,
                    AuditConstants.ENTITY_BED_ALLOCATION, inpatientId, refusal);
            throw refusal;
        }
        String departmentCode = record.getAdmittingDepartment().getDepartmentCode();
        return bedRepository.findBedRows(Set.of(departmentCode), InpatientConstants.BED_OCCUPANT_STATUS).stream()
                .filter(bed -> BedStatus.AVAILABLE.name().equals(bed.bedStatus()))
                .map(bed -> BedMapper.toCard(bed, List.of()))
                .toList();
    }

    @Override
    public Idempotent<BedDetailResponse> allocateBed(Caller caller, String inpatientId, String bedId) {
        try {
            return writeTransaction.execute(transaction -> allocate(caller, inpatientId, bedId));
        } catch (DataIntegrityViolationException violation) {
            // Past the locks only the unique indexes can still refuse: another request got the bed or the patient.
            AppException refusal = new AppException(refusedByIndex(violation));
            InpatientBedSupport.recordRefusal(audit, caller.userId(), AuditConstants.ACTION_ADD,
                    AuditConstants.ENTITY_BED_ALLOCATION, inpatientId, refusal);
            throw refusal;
        } catch (AppException refusal) {
            InpatientBedSupport.recordRefusal(audit, caller.userId(), AuditConstants.ACTION_ADD,
                    AuditConstants.ENTITY_BED_ALLOCATION, inpatientId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the locks, the checks, the stay, the bed, the record and their trace. */
    private Idempotent<BedDetailResponse> allocate(Caller caller, String inpatientId, String bedId) {
        InpatientRecord record = inpatientRepository.findByIdForUpdate(inpatientId)
                .orElseThrow(() -> new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND));
        InpatientBedSupport.requireWorksInTreatingDepartment(caller, record);
        Bed bed = bedRepository.findByIdForUpdate(bedId)
                .orElseThrow(() -> new AppException(InpatientErrorCode.BED_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(caller.userId()).orElse(null);

        if (alreadyGivenBy(staffId, record, bed)) {
            return Idempotent.replay(InpatientBedSupport.detailOf(bedRepository, bed.getBedId(), clock.instant()));
        }
        requireWaitingForBed(record);
        InpatientBedSupport.requireBedOfTreatingDepartment(record, bed);
        InpatientBedSupport.requireFree(bed);

        Instant now = clock.instant();
        String usageId = InpatientConstants.BED_USAGE_ID_PREFIX + UUID.randomUUID();
        MedicalStaff nurse = staffId == null ? null : medicalStaffRepository.getReferenceById(staffId);
        usageRepository.save(BedUsageHistory.builder()
                .historyId(usageId)
                .inpatientRecord(record)
                .bed(bed)
                .startTime(now)
                .assignedBy(nurse)
                .createdAt(now)
                .build());
        statusChanger.change(bed, BedStatus.OCCUPIED, now, nurse, InpatientConstants.BED_ALLOCATION_REASON);
        record.setStatus(InpatientStatus.UNDER_TREATMENT.name());
        record.setCurrentBed(bed);
        record.setAdmissionDateTime(now);
        record.setUpdatedAt(now);
        inpatientRepository.flush();

        recordAllocation(caller.userId(), usageId, record, bed, staffId);
        bedEvents.bedChanged(bed.getBedId());
        return Idempotent.fresh(InpatientBedSupport.detailOf(bedRepository, bed.getBedId(), now));
    }

    /** The same person asking again for the bed the patient was given: nothing is done, nothing is traced. */
    private boolean alreadyGivenBy(String staffId, InpatientRecord record, Bed bed) {
        if (staffId == null || record.getCurrentBed() == null
                || !record.getCurrentBed().getBedId().equals(bed.getBedId())
                || !InpatientStatus.UNDER_TREATMENT.name().equals(record.getStatus())) {
            return false;
        }
        return usageRepository.findOpenByInpatient(record.getInpatientId())
                .map(usage -> usage.getAssignedBy() != null && staffId.equals(usage.getAssignedBy().getStaffId()))
                .orElse(false);
    }

    // ------------------------------------------------------------------
    // Who may, and in which state
    // ------------------------------------------------------------------

    /** Only a patient who waits, and has no bed yet, is given one. */
    private static void requireWaitingForBed(InpatientRecord record) {
        if (!InpatientStatus.INITIALIZED.name().equals(record.getStatus()) || record.getCurrentBed() != null) {
            throw new AppException(InpatientErrorCode.INPATIENT_NOT_WAITING_FOR_BED);
        }
    }

    private static InpatientErrorCode refusedByIndex(DataIntegrityViolationException violation) {
        String message = String.valueOf(violation.getMostSpecificCause().getMessage());
        return message.contains(InpatientConstants.UNIQUE_OPEN_USAGE_PER_INPATIENT)
                ? InpatientErrorCode.INPATIENT_NOT_WAITING_FOR_BED : InpatientErrorCode.BED_NOT_AVAILABLE;
    }

    // ------------------------------------------------------------------
    // Trace
    // ------------------------------------------------------------------

    /** Only codes are recorded, never the name of the patient. */
    private void recordAllocation(String actorUserId, String usageId, InpatientRecord record, Bed bed,
                                  String staffId) {
        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_ALLOCATION, usageId,
                AuditJson.object()
                        .put("inpatientId", record.getInpatientId())
                        .put("bedId", bed.getBedId())
                        .put("departmentCode", bed.getDepartment().getDepartmentCode())
                        .put("assignedBy", staffId)
                        .build());
    }
}
