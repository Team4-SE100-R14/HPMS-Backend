package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.inpatient.DischargeRequest;
import com.hpms.dto.response.inpatient.DischargeResponse;
import com.hpms.dto.response.inpatient.DischargeResponse.ReleasedBed;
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
import com.hpms.service.inpatient.InpatientDischargeService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;

/**
 * Discharges the patient and frees the bed.
 *
 * <p><b>Locks.</b> The record first, then its bed, then the open stay: the order of the allocation and of the change
 * of bed, so a discharge racing with a transfer of the same patient waits for it and then finds the record and its
 * bed as the transfer left them. The record row is taken {@code FOR UPDATE}, which waits for the notes and the vital
 * signs being charted (they hold it {@code FOR SHARE}), so nothing is charted on a record while it is closed.
 *
 * <p><b>One transaction.</b> The record, the stay, the bed and its history change together or not at all; the board
 * of the ward is told after the commit. The summary of the treatment is the discharged and locked record itself,
 * linked to the health record of the patient.
 */
@Service
public class InpatientDischargeServiceImpl implements InpatientDischargeService {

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

    public InpatientDischargeServiceImpl(InpatientRecordRepository inpatientRepository, BedRepository bedRepository,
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
    public Idempotent<DischargeResponse> discharge(Caller caller, String inpatientId, DischargeRequest request) {
        try {
            return writeTransaction.execute(transaction -> close(caller, inpatientId, request));
        } catch (DataIntegrityViolationException violation) {
            // The database refused the closing: the record or its bed no longer agree with what was checked.
            AppException refusal = new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED);
            recordRefusal(caller.userId(), inpatientId, refusal);
            throw refusal;
        } catch (AppException refusal) {
            recordRefusal(caller.userId(), inpatientId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the locks, the checks, the record, the stay, the bed and their trace. */
    private Idempotent<DischargeResponse> close(Caller caller, String inpatientId, DischargeRequest request) {
        InpatientRecord record = inpatientRepository.findByIdForUpdate(inpatientId)
                .orElseThrow(() -> new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(caller.userId()).orElse(null);
        requireVisible(caller, staffId, record);
        requireDoctorInCharge(staffId, record);

        if (alreadyDischargedWith(record, request)) {
            return Idempotent.replay(responseOf(record, record.getCurrentBed()));
        }
        requireUnderTreatment(record);
        Bed bed = record.getCurrentBed();
        if (bed == null) {
            throw new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED);
        }
        Bed lockedBed = bedRepository.findByIdForUpdate(bed.getBedId())
                .orElseThrow(() -> new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED));
        BedUsageHistory stay = usageRepository.findOpenByInpatientForUpdate(inpatientId)
                .filter(open -> open.getBed().getBedId().equals(lockedBed.getBedId()))
                .orElseThrow(() -> new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED));
        if (!BedStatus.OCCUPIED.name().equals(lockedBed.getBedStatus())) {
            throw new AppException(InpatientErrorCode.SOURCE_BED_NOT_LINKED);
        }

        Instant now = clock.instant();
        MedicalStaff doctor = medicalStaffRepository.getReferenceById(staffId);
        stay.setEndTime(now);
        stay.setReleaseReason(InpatientConstants.DISCHARGE_RELEASE_REASON);
        stay.setReleasedBy(doctor);
        statusChanger.change(lockedBed, BedStatus.MAINTENANCE, now, doctor, InpatientConstants.BED_DISCHARGE_REASON);
        record.setStatus(InpatientStatus.DISCHARGED.name());
        record.setDischargeDateTime(now);
        record.setLockedAt(now);
        record.setDischargeConclusion(request.conclusion());
        record.setDischargeCondition(request.dischargeCondition());
        record.setFollowUpInstructions(request.followUpInstructions());
        record.setCurrentBed(null);
        record.setUpdatedAt(now);
        inpatientRepository.flush();

        recordDischarge(caller.userId(), record, lockedBed, staffId);
        bedEvents.bedChanged(lockedBed.getBedId());
        return Idempotent.fresh(responseOf(record, lockedBed));
    }

    /** The same texts asked again for a record that is already discharged: nothing is done, nothing is traced. */
    private static boolean alreadyDischargedWith(InpatientRecord record, DischargeRequest request) {
        return InpatientStatus.DISCHARGED.name().equals(record.getStatus())
                && request.conclusion().equals(record.getDischargeConclusion())
                && request.dischargeCondition().equals(record.getDischargeCondition())
                && request.followUpInstructions().equals(record.getFollowUpInstructions());
    }

    private static DischargeResponse responseOf(InpatientRecord record, Bed freedBed) {
        ReleasedBed released = freedBed == null ? null : new ReleasedBed(freedBed.getBedId(),
                BedStatus.valueOf(freedBed.getBedStatus()).onBoard());
        return new DischargeResponse(record.getInpatientId(), record.getStatus(), record.getAdmissionDateTime(),
                record.getDischargeDateTime(), record.getLockedAt(), released, record.getDischargeConclusion(),
                record.getDischargeCondition(), record.getFollowUpInstructions());
    }

    // ------------------------------------------------------------------
    // Who may, and in which state
    // ------------------------------------------------------------------

    /** A record of another department is not told apart from one that does not exist, unless the caller is in charge. */
    private static void requireVisible(Caller caller, String staffId, InpatientRecord record) {
        Collection<String> departments = caller.departmentCodes();
        boolean worksInDepartment = departments != null
                && departments.contains(record.getAdmittingDepartment().getDepartmentCode());
        if (!worksInDepartment && !isDoctorInCharge(staffId, record)) {
            throw new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND);
        }
    }

    private static boolean isDoctorInCharge(String staffId, InpatientRecord record) {
        return staffId != null && staffId.equals(record.getAttendingDoctor().getStaffId());
    }

    /** Only the doctor in charge discharges the patient. */
    private static void requireDoctorInCharge(String staffId, InpatientRecord record) {
        if (!isDoctorInCharge(staffId, record)) {
            throw new AppException(InpatientErrorCode.NOT_ATTENDING_DOCTOR);
        }
    }

    /** Only a patient who lies in a bed is discharged. */
    private static void requireUnderTreatment(InpatientRecord record) {
        if (!InpatientStatus.UNDER_TREATMENT.name().equals(record.getStatus())) {
            throw new AppException(InpatientErrorCode.INPATIENT_NOT_UNDER_TREATMENT);
        }
    }

    // ------------------------------------------------------------------
    // Trace
    // ------------------------------------------------------------------

    /** Only codes and the two statuses are recorded, never the texts: the trail is not a second medical record. */
    private void recordDischarge(String actorUserId, InpatientRecord record, Bed bed, String staffId) {
        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_INPATIENT,
                record.getInpatientId(), AuditJson.object()
                        .put("fromStatus", InpatientStatus.UNDER_TREATMENT.name())
                        .put("toStatus", InpatientStatus.DISCHARGED.name())
                        .put("bedId", bed.getBedId())
                        .put("doctorId", staffId)
                        .build());
    }

    /** Keeps a trace of a refused request (in its own short transaction); the reason is the error code. */
    private void recordRefusal(String actorUserId, String inpatientId, AppException refusal) {
        String target = inpatientId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? inpatientId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : inpatientId;
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_INPATIENT, target,
                AuditJson.object().put("reason", refusal.getCode()).build());
    }
}
