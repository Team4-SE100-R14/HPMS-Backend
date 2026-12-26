package com.hpms.service.paraclinical.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.paraclinical.SaveResultRequest;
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
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.common.Idempotent;
import com.hpms.service.paraclinical.ParaclinicalAccessPolicy;
import com.hpms.service.paraclinical.ParaclinicalOrderCompletedEvent;
import com.hpms.service.paraclinical.ParaclinicalWorkflowService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
public class ParaclinicalWorkflowServiceImpl implements ParaclinicalWorkflowService {

    private static final String REFUSAL_NOT_TECHNICIAN = "NOT_TECHNICIAN";
    private static final String REFUSAL_NOT_PENDING = "NOT_PENDING";

    private final ParaclinicalOrderRepository orderRepository;
    private final ParaclinicalOrderDetailRepository detailRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final MediaAttachmentRepository attachmentRepository;
    private final ResultWorkGuard resultGuard;
    private final ParaclinicalAccessPolicy accessPolicy;
    private final ApplicationEventPublisher events;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public ParaclinicalWorkflowServiceImpl(ParaclinicalOrderRepository orderRepository,
                                           ParaclinicalOrderDetailRepository detailRepository,
                                           MedicalStaffRepository medicalStaffRepository,
                                           MediaAttachmentRepository attachmentRepository,
                                           ResultWorkGuard resultGuard,
                                           ParaclinicalAccessPolicy accessPolicy,
                                           ApplicationEventPublisher events,
                                           AccountAuditRecorder audit,
                                           Clock clock) {
        this.orderRepository = orderRepository;
        this.detailRepository = detailRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.attachmentRepository = attachmentRepository;
        this.resultGuard = resultGuard;
        this.accessPolicy = accessPolicy;
        this.events = events;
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
    @Transactional(readOnly = true)
    public Page<WorklistItemResponse> myWorklist(ParaclinicalServiceType type, ParaclinicalStatus status,
                                                 String actorUserId, Pageable pageable) {
        String staffId = accessPolicy.technicianStaffId(actorUserId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.TECHNICIAN_ONLY));
        List<String> statuses = status == null
                ? List.of(ParaclinicalStatus.PROCESSING.name(), ParaclinicalStatus.COMPLETED.name())
                : List.of(status.name());
        return detailRepository.findTechnicianHistory(staffId, type == null ? null : type.name(), statuses, pageable)
                .map(ParaclinicalMapper::toWorklistItem);
    }

    @Override
    @Transactional(readOnly = true)
    public ParaclinicalDetailUpdateResponse getDetail(String detailId, String actorUserId) {
        if (accessPolicy.technicianStaffId(actorUserId).isEmpty()) {
            throw new AppException(ParaclinicalErrorCode.TECHNICIAN_ONLY);
        }
        ParaclinicalOrderDetail detail = detailRepository.findDetailWithOrderById(detailId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
        ParaclinicalOrder order = detail.getOrder();
        return new ParaclinicalDetailUpdateResponse(order.getOrderId(), order.getOverallStatus(),
                ParaclinicalMapper.toDetail(detail, attachmentRepository.findByDetailIds(List.of(detailId))));
    }

    @Override
    @Transactional
    public Idempotent<ParaclinicalDetailUpdateResponse> accept(String detailId, String actorUserId) {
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
        if (isTakenBy(detail, staffId)) {
            // the same technician again (a double click, a retry after a lost response): the line is theirs already
            return Idempotent.replay(new ParaclinicalDetailUpdateResponse(order.getOrderId(), order.getOverallStatus(),
                    ParaclinicalMapper.toDetail(detail, attachmentRepository.findByDetailIds(List.of(detailId)))));
        }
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
        return Idempotent.fresh(new ParaclinicalDetailUpdateResponse(order.getOrderId(), order.getOverallStatus(),
                ParaclinicalMapper.toDetail(detail, List.of())));
    }

    @Override
    @Transactional
    public Idempotent<ParaclinicalDetailUpdateResponse> saveResult(String detailId, SaveResultRequest request,
                                                                   String actorUserId) {
        // the order lock serialises everything that changes this order's lines: two technicians saving the last two
        // results at the same moment queue here, so exactly one of them sees the order become complete
        ParaclinicalOrder order = orderRepository.findByDetailIdForUpdate(detailId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
        String quantitative = blankToNull(request == null ? null : request.quantitativeResult());
        String qualitative = blankToNull(request == null ? null : request.qualitativeConclusion());

        // the same result again from the technician who saved it: answer with it, change nothing (checked before the
        // guard, which would refuse a line that is no longer in progress)
        String technicianStaffId = accessPolicy.technicianStaffId(actorUserId).orElse(null);
        if (technicianStaffId != null) {
            ParaclinicalOrderDetail saved = detailRepository.findById(detailId).orElse(null);
            if (saved != null && ParaclinicalStatus.COMPLETED.is(saved.getDetailStatus())
                    && isTakenBy(saved, technicianStaffId)
                    && Objects.equals(quantitative, saved.getQuantitativeResult())
                    && Objects.equals(qualitative, saved.getQualitativeConclusion())) {
                return Idempotent.replay(new ParaclinicalDetailUpdateResponse(order.getOrderId(), order.getOverallStatus(),
                        ParaclinicalMapper.toDetail(saved, attachmentRepository.findByDetailIds(List.of(detailId)))));
            }
        }

        ResultWorkGuard.Authorized who = resultGuard.authorize(
                detailId, actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PARACLINICAL_DETAIL);
        if (quantitative == null && qualitative == null) {
            throw new AppException(ParaclinicalErrorCode.RESULT_REQUIRED);
        }

        ParaclinicalOrderDetail detail = who.detail();
        Instant now = clock.instant();
        String orderStatusBefore = order.getOverallStatus();
        detail.setQuantitativeResult(quantitative);
        detail.setQualitativeConclusion(qualitative);
        detail.setDetailStatus(ParaclinicalStatus.COMPLETED.name());
        detail.setCompletedTime(now);
        detail.setUpdatedAt(now);
        recalculateOrder(order, now);

        // only states are recorded, never the result text: the audit trail is not a second medical record
        AuditJson diff = AuditJson.object()
                .put("orderId", order.getOrderId())
                .put("hasQuantitativeResult", quantitative != null)
                .put("hasQualitativeConclusion", qualitative != null)
                .change("status", ParaclinicalStatus.PROCESSING.name(), ParaclinicalStatus.COMPLETED.name())
                .change("orderStatus", orderStatusBefore, order.getOverallStatus());
        if (ParaclinicalStatus.COMPLETED.is(order.getOverallStatus())) {
            announceCompletion(order, now);
        }
        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PARACLINICAL_DETAIL, detailId,
                diff.build());
        return Idempotent.fresh(new ParaclinicalDetailUpdateResponse(order.getOrderId(), order.getOverallStatus(),
                ParaclinicalMapper.toDetail(detail, attachmentRepository.findByDetailIds(List.of(detailId)))));
    }

    /** Whether the line was taken by this technician (it may be in progress or already finished since). */
    private static boolean isTakenBy(ParaclinicalOrderDetail detail, String staffId) {
        return !ParaclinicalStatus.PENDING.is(detail.getDetailStatus())
                && detail.getTechnician() != null && staffId.equals(detail.getTechnician().getStaffId());
    }

    /**
     * The last result is in: the ordering doctor is told (after the commit). The encounter stays in "awaiting
     * results": it returns to "in progress" only when the doctor confirms reading the results (diagram 3), which
     * {@code ParaclinicalOrderService.acknowledge} does.
     */
    private void announceCompletion(ParaclinicalOrder order, Instant now) {
        if (order.getOrderedBy() != null) {
            events.publishEvent(new ParaclinicalOrderCompletedEvent(order.getOrderId(),
                    order.getEncounter().getEncounterId(), order.getOrderedBy().getAccount().getUserId(), now));
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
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
