package com.hpms.service.paraclinical.impl;

import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.BaseErrorCode;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.service.paraclinical.ParaclinicalAccessPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Component;

/**
 * The one check behind everything a technician does to the result of a service line (entering it, attaching files,
 * removing files): only a technician, only while the line is in progress, and only the technician who took it. A
 * refused attempt is recorded in its own transaction so the trace survives the failed request.
 *
 * <p>Checked in this order, so each person gets the most useful refusal: a doctor is told that results are not
 * theirs to change, another role that results belong to technicians, then a line that is not in progress, then a
 * line someone else took. Must run inside a transaction: it reads the line.
 */
@Component
public class ResultWorkGuard {

    private static final String REFUSAL_DOCTOR = "DOCTOR_CANNOT_EDIT";
    private static final String REFUSAL_NOT_TECHNICIAN = "NOT_TECHNICIAN";
    private static final String REFUSAL_NOT_PROCESSING = "NOT_PROCESSING";
    private static final String REFUSAL_NOT_ASSIGNED = "NOT_ASSIGNED";

    private final ParaclinicalAccessPolicy accessPolicy;
    private final ParaclinicalOrderDetailRepository detailRepository;
    private final AccountAuditRecorder audit;

    public ResultWorkGuard(ParaclinicalAccessPolicy accessPolicy,
                           ParaclinicalOrderDetailRepository detailRepository,
                           AccountAuditRecorder audit) {
        this.accessPolicy = accessPolicy;
        this.detailRepository = detailRepository;
        this.audit = audit;
    }

    /** A service line a technician may work on, with the technician's staff code. */
    public record Authorized(String staffId, ParaclinicalOrderDetail detail) {
    }

    /**
     * @param auditAction  action recorded when the attempt is refused
     * @param auditEntity  data entity recorded when the attempt is refused
     */
    public Authorized authorize(String detailId, String actorUserId, String auditAction, String auditEntity) {
        String staffId = accessPolicy.technicianStaffId(actorUserId).orElse(null);
        if (staffId == null) {
            if (accessPolicy.isDoctor(actorUserId)) {
                throw refuse(actorUserId, auditAction, auditEntity, detailId, REFUSAL_DOCTOR,
                        ParaclinicalErrorCode.DOCTOR_CANNOT_EDIT_RESULT);
            }
            throw refuse(actorUserId, auditAction, auditEntity, detailId, REFUSAL_NOT_TECHNICIAN,
                    ParaclinicalErrorCode.RESULT_TECHNICIAN_ONLY);
        }
        ParaclinicalOrderDetail detail = detailRepository.findById(detailId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
        if (!ParaclinicalStatus.PROCESSING.is(detail.getDetailStatus())) {
            throw refuse(actorUserId, auditAction, auditEntity, detailId, REFUSAL_NOT_PROCESSING,
                    ParaclinicalErrorCode.DETAIL_NOT_PROCESSING);
        }
        if (detail.getTechnician() == null || !staffId.equals(detail.getTechnician().getStaffId())) {
            throw refuse(actorUserId, auditAction, auditEntity, detailId, REFUSAL_NOT_ASSIGNED,
                    ParaclinicalErrorCode.NOT_ASSIGNED_TECHNICIAN);
        }
        return new Authorized(staffId, detail);
    }

    /**
     * Authorizes the assigned technician regardless of whether the detail has already left {@code PROCESSING}
     * (used for aborting in-flight unattached multipart uploads after result completion).
     */
    public Authorized authorizeAssignedTechnician(String detailId, String actorUserId,
                                                  String auditAction, String auditEntity) {
        String staffId = accessPolicy.technicianStaffId(actorUserId).orElse(null);
        if (staffId == null) {
            if (accessPolicy.isDoctor(actorUserId)) {
                throw refuse(actorUserId, auditAction, auditEntity, detailId, REFUSAL_DOCTOR,
                        ParaclinicalErrorCode.DOCTOR_CANNOT_EDIT_RESULT);
            }
            throw refuse(actorUserId, auditAction, auditEntity, detailId, REFUSAL_NOT_TECHNICIAN,
                    ParaclinicalErrorCode.RESULT_TECHNICIAN_ONLY);
        }
        ParaclinicalOrderDetail detail = detailRepository.findById(detailId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
        if (detail.getTechnician() == null || !staffId.equals(detail.getTechnician().getStaffId())) {
            throw refuse(actorUserId, auditAction, auditEntity, detailId, REFUSAL_NOT_ASSIGNED,
                    ParaclinicalErrorCode.NOT_ASSIGNED_TECHNICIAN);
        }
        return new Authorized(staffId, detail);
    }

    private AppException refuse(String actorUserId, String action, String entity, String detailId, String reason,
                                BaseErrorCode error) {
        audit.recordRefusal(actorUserId, action, entity, detailId, AuditJson.object().put("reason", reason).build());
        return new AppException(error);
    }
}
