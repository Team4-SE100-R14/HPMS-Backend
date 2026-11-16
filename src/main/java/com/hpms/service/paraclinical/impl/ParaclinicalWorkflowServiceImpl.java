package com.hpms.service.paraclinical.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.paraclinical.ParaclinicalDetailUpdateResponse;
import com.hpms.dto.response.paraclinical.WorklistItemResponse;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.enums.ParaclinicalServiceType;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.BaseErrorCode;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.mapper.ParaclinicalMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.service.paraclinical.ParaclinicalAccessPolicy;
import com.hpms.service.paraclinical.ParaclinicalWorkflowService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class ParaclinicalWorkflowServiceImpl implements ParaclinicalWorkflowService {

    private static final String REFUSAL_NOT_TECHNICIAN = "NOT_TECHNICIAN";
    private static final String REFUSAL_NOT_PENDING = "NOT_PENDING";

    private final ParaclinicalOrderRepository orderRepository;
    private final ParaclinicalOrderDetailRepository detailRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final ParaclinicalAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public ParaclinicalWorkflowServiceImpl(ParaclinicalOrderRepository orderRepository,
                                           ParaclinicalOrderDetailRepository detailRepository,
                                           MedicalStaffRepository medicalStaffRepository,
                                           ParaclinicalAccessPolicy accessPolicy,
                                           AccountAuditRecorder audit,
                                           Clock clock) {
        this.orderRepository = orderRepository;
        this.detailRepository = detailRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<WorklistItemResponse> worklist(ParaclinicalServiceType type, ParaclinicalStatus status,
                                               Pageable pageable) {
        List<String> statuses = status == null
                ? List.of(ParaclinicalStatus.PENDING.name(), ParaclinicalStatus.PROCESSING.name())
                : List.of(status.name());
        return detailRepository.findWorklist(type == null ? null : type.name(), statuses, pageable)
                .map(ParaclinicalMapper::toWorklistItem);
    }

    @Override
    @Transactional
    public ParaclinicalDetailUpdateResponse accept(String detailId, String actorUserId) {
        String staffId = accessPolicy.technicianStaffId(actorUserId).orElse(null);
        if (staffId == null) {
            refuse(actorUserId, detailId, REFUSAL_NOT_TECHNICIAN, ParaclinicalErrorCode.TECHNICIAN_ONLY);
        }

        // the order lock serialises everything that changes the lines of one order, and the line is read after it
        // is held, so a line taken by someone else a moment ago is seen as taken
        ParaclinicalOrder order = orderRepository.findByDetailIdForUpdate(detailId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
        ParaclinicalOrderDetail detail = detailRepository.findById(detailId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
        if (!ParaclinicalStatus.PENDING.is(detail.getDetailStatus())) {
            refuse(actorUserId, detailId, REFUSAL_NOT_PENDING, ParaclinicalErrorCode.DETAIL_NOT_PENDING);
        }

        Instant now = clock.instant();
        String orderStatusBefore = order.getOverallStatus();
        detail.setDetailStatus(ParaclinicalStatus.PROCESSING.name());
        detail.setTechnician(medicalStaffRepository.getReferenceById(staffId));
        detail.setStartedTime(now);
        detail.setUpdatedAt(now);
        recalculateOrder(order, now);

        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PARACLINICAL_DETAIL, detailId,
                AuditJson.object()
                        .put("orderId", order.getOrderId())
                        .put("technicianId", staffId)
                        .change("status", ParaclinicalStatus.PENDING.name(), ParaclinicalStatus.PROCESSING.name())
                        .change("orderStatus", orderStatusBefore, order.getOverallStatus())
                        .build());
        return new ParaclinicalDetailUpdateResponse(order.getOrderId(), order.getOverallStatus(),
                ParaclinicalMapper.toDetail(detail, List.of()));
    }

    /**
     * Sets the order's status from its lines (PENDING, PROCESSING or COMPLETED; see {@link ParaclinicalStatus#ofOrder}).
     * The query flushes the line just changed first, so it is counted with its new status.
     */
    private void recalculateOrder(ParaclinicalOrder order, Instant now) {
        order.setOverallStatus(ParaclinicalStatus.ofOrder(detailRepository.findStatusesByOrderId(order.getOrderId())).name());
        order.setUpdatedAt(now);
    }

    /** Keeps a trace of the refused attempt (its own transaction survives the rollback), then fails the request. */
    private void refuse(String actorUserId, String detailId, String reason, BaseErrorCode error) {
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PARACLINICAL_DETAIL,
                detailId, AuditJson.object().put("reason", reason).build());
        throw new AppException(error);
    }
}
