package com.hpms.service.inpatient.impl;

import com.hpms.constant.InpatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.enums.BedStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.mapper.BedMapper;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.service.encounter.Caller;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Shared bed guards, detail projection lookup, and refusal audit recording for inpatient services. */
final class InpatientBedSupport {

    private InpatientBedSupport() {
    }

    static boolean worksInTreatingDepartment(Caller caller, InpatientRecord record) {
        Collection<String> departments = caller.departmentCodes();
        return departments != null && departments.contains(record.getAdmittingDepartment().getDepartmentCode());
    }

    /** A record of another department is not told apart from one that does not exist. */
    static void requireWorksInTreatingDepartment(Caller caller, InpatientRecord record) {
        if (!worksInTreatingDepartment(caller, record)) {
            throw new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND);
        }
    }

    static void requireBedOfTreatingDepartment(InpatientRecord record, Bed bed) {
        String treating = record.getAdmittingDepartment().getDepartmentCode();
        if (!treating.equals(bed.getDepartment().getDepartmentCode())) {
            throw new AppException(InpatientErrorCode.BED_OUTSIDE_TREATMENT_DEPARTMENT);
        }
    }

    /** Only a free bed is given: one in use or under maintenance is refused. */
    static void requireFree(Bed bed) {
        if (!BedStatus.AVAILABLE.name().equals(bed.getBedStatus())) {
            throw new AppException(InpatientErrorCode.BED_NOT_AVAILABLE);
        }
    }

    static BedDetailResponse detailOf(BedRepository bedRepository, String bedId, Instant now) {
        BedRow row = bedRepository.findBedRow(bedId, InpatientConstants.BED_OCCUPANT_STATUS).orElseThrow();
        return BedMapper.toDetail(row, List.of(), now);
    }

    /** An identifier from the URL can be any length, the audit target column is not. */
    static String auditTargetOf(String targetId) {
        if (targetId == null) {
            return null;
        }
        return targetId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? targetId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : targetId;
    }

    /** Keeps a trace of a refused request (in its own short transaction); the reason is the error code. */
    static void recordRefusal(AccountAuditRecorder audit, String actorUserId, String action, String dataEntity,
                              String targetId, AppException refusal) {
        audit.recordRefusal(actorUserId, action, dataEntity, auditTargetOf(targetId),
                AuditJson.object().put("reason", refusal.getCode()).build());
    }
}
