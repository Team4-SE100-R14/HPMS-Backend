package com.hpms.service.patient.impl;

import com.hpms.config.StorageProperties;
import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultDetailResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultSummaryResponse;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.PatientResultRow;
import com.hpms.service.patient.PatientParaclinicalPortalService;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PatientParaclinicalPortalServiceImpl implements PatientParaclinicalPortalService {

    private static final Logger log = LoggerFactory.getLogger(PatientParaclinicalPortalServiceImpl.class);

    private static final String CARD_RESULTS = "paraclinical-results";
    private static final String CARD_RESULT = "paraclinical-result";
    private static final String CARD_RESULT_FILE = "paraclinical-result-file";

    private final PortalPatientResolver patients;
    private final ParaclinicalOrderDetailRepository detailRepository;
    private final MediaAttachmentRepository attachmentRepository;
    private final ObjectStorage storage;
    private final StorageProperties storageProperties;
    private final AccountAuditRecorder audit;

    public PatientParaclinicalPortalServiceImpl(PortalPatientResolver patients,
                                                ParaclinicalOrderDetailRepository detailRepository,
                                                MediaAttachmentRepository attachmentRepository,
                                                ObjectStorage storage, StorageProperties storageProperties,
                                                AccountAuditRecorder audit) {
        this.patients = patients;
        this.detailRepository = detailRepository;
        this.attachmentRepository = attachmentRepository;
        this.storage = storage;
        this.storageProperties = storageProperties;
        this.audit = audit;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public Page<PatientParaclinicalResultSummaryResponse> listPublishedResults(String userId, String requestedPatientId,
                                                               Pageable pageable) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_RESULTS);

        Page<PatientParaclinicalResultSummaryResponse> page = detailRepository
                .findPublishedByPatient(patient.getPatientId(), ParaclinicalStatus.COMPLETED.name(), pageable)
                .map(PatientParaclinicalPortalServiceImpl::toSummary);

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_RESULTS)
                        .put("count", String.valueOf(page.getNumberOfElements()))
                        .build());
        return page;
    }

    /** Not read-only for the same reason as {@link #listPublishedResults}. */
    @Override
    @Transactional
    public PatientParaclinicalResultDetailResponse getPublishedResult(String userId, String requestedPatientId,
            String detailId) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_RESULT);
        ParaclinicalOrderDetail detail = requirePublished(userId, patient, detailId);

        List<PatientParaclinicalResultDetailResponse.Attachment> files = attachmentRepository
                .findByDetailIds(List.of(detailId)).stream()
                .map(file -> new PatientParaclinicalResultDetailResponse.Attachment(file.getAttachmentId(),
                        file.getOriginalFileName(), file.getMimeType(), file.getFileSizeBytes()))
                .toList();
        String orderedBy = detail.getOrder().getOrderedBy() == null ? null
                : detail.getOrder().getOrderedBy().getFullName();
        PatientParaclinicalResultDetailResponse response = new PatientParaclinicalResultDetailResponse(
                detail.getDetailId(), detail.getOrder().getOrderId(), detail.getService().getServiceName(),
                detail.getServiceType(), detail.getCompletedTime(), ParaclinicalStatus.COMPLETED.name(),
                detail.getOrder().getEncounter().getEncounterId(), orderedBy, detail.getQuantitativeResult(),
                detail.getQualitativeConclusion(), files);

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, detailId,
                AuditJson.object()
                        .put("card", CARD_RESULT)
                        .put("attachmentCount", String.valueOf(files.size()))
                        .build());
        return response;
    }

    /**
     * Not read-only for the same reason as {@link #listPublishedResults}: the access is recorded in this
     * transaction, so no URL is handed out for a file whose access could not be recorded. Signing the URL is a
     * local computation.
     */
    @Override
    @Transactional
    public AttachmentDownloadResponse downloadUrl(String userId, String requestedPatientId, String detailId,
                                                  String attachmentId) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_RESULT_FILE);
        requirePublished(userId, patient, detailId);

        MediaAttachment file = attachmentRepository.findByIdForDownload(attachmentId)
                .filter(found -> found.getOrderDetail().getDetailId().equals(detailId))
                .orElseThrow(() -> new AppException(PatientErrorCode.PORTAL_RESULT_NOT_FOUND));

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_MEDIA_ATTACHMENT, attachmentId,
                AuditJson.object().put("card", CARD_RESULT_FILE).put("detailId", detailId).build());

        String url = storage.presignDownload(file.getFilePath(), file.getOriginalFileName(), file.getMimeType());
        return new AttachmentDownloadResponse(url, file.getOriginalFileName(), file.getMimeType(),
                storageProperties.urlTtl().toSeconds());
    }

    /**
     * The service line when it is the patient's, completed, and in an order the doctor has confirmed. Anything else is
     * the same "not found", and a line of another patient is also audited as a refusal in its own transaction.
     */
    private ParaclinicalOrderDetail requirePublished(String userId, Patient patient, String detailId) {
        ParaclinicalOrderDetail detail = detailRepository.findWithOrderAndPatientById(detailId)
                .orElseThrow(() -> new AppException(PatientErrorCode.PORTAL_RESULT_NOT_FOUND));
        String owner = detail.getOrder().getEncounter().getPatient().getPatientId();
        if (!patient.getPatientId().equals(owner)) {
            audit.recordRefusal(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL,
                    PortalPatientResolver.fitAuditTargetLength(detailId),
                    AuditJson.object().put("card", CARD_RESULT).put("reason", "other_patient").build());
            log.warn("User ID: {} asked for a paraclinical result of another patient", userId);
            throw new AppException(PatientErrorCode.PORTAL_RESULT_NOT_FOUND);
        }
        if (!ParaclinicalStatus.COMPLETED.is(detail.getDetailStatus()) || detail.getOrder().getAcknowledgedAt() == null) {
            throw new AppException(PatientErrorCode.PORTAL_RESULT_NOT_FOUND);
        }
        return detail;
    }

    private static PatientParaclinicalResultSummaryResponse toSummary(PatientResultRow row) {
        return new PatientParaclinicalResultSummaryResponse(row.detailId(), row.orderId(), row.serviceName(),
                row.serviceType(), row.completedTime() == null ? null
                : row.completedTime().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate(),
                ParaclinicalStatus.COMPLETED.name(), row.encounterId(), row.attachmentCount());
    }
}
