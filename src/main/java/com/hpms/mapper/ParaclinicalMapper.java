package com.hpms.mapper;

import com.hpms.dto.response.paraclinical.AdminParaclinicalServiceResponse;
import com.hpms.dto.response.paraclinical.MediaAttachmentResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalDetailResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalServiceResponse;
import com.hpms.dto.response.paraclinical.WorklistItemResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.entity.paraclinical.ParaclinicalService;
import com.hpms.entity.patient.Patient;

import java.util.List;
import java.util.Map;

/**
 * Maps paraclinical entities to response records so no entity leaves the service layer.
 */
public final class ParaclinicalMapper {

    private ParaclinicalMapper() {
    }

    public static ParaclinicalServiceResponse toService(ParaclinicalService service) {
        return new ParaclinicalServiceResponse(
                service.getServiceCode(),
                service.getServiceName(),
                service.getServiceType(),
                service.getDescription(),
                Boolean.TRUE.equals(service.getRequiresMediaAttachment()));
    }

    public static AdminParaclinicalServiceResponse toAdminService(ParaclinicalService service) {
        return new AdminParaclinicalServiceResponse(
                service.getServiceCode(),
                service.getServiceName(),
                service.getServiceType(),
                service.getDescription(),
                Boolean.TRUE.equals(service.getRequiresMediaAttachment()),
                Boolean.TRUE.equals(service.getIsActive()));
    }

    public static ParaclinicalOrderResponse toOrder(ParaclinicalOrder order, List<ParaclinicalOrderDetail> details,
                                                    Map<String, List<MediaAttachment>> attachmentsByDetail) {
        MedicalStaff doctor = order.getOrderedBy();
        return new ParaclinicalOrderResponse(
                order.getOrderId(),
                order.getEncounter().getEncounterId(),
                order.getProvisionalDiagnosis(),
                order.getOverallStatus(),
                order.getOrderDateTime(),
                doctor == null ? null : doctor.getStaffId(),
                doctor == null ? null : doctor.getFullName(),
                order.getAcknowledgedAt(),
                order.getAcknowledgedBy() == null ? null : order.getAcknowledgedBy().getStaffId(),
                details.stream()
                        .map(detail -> toDetail(detail, attachmentsByDetail.getOrDefault(detail.getDetailId(), List.of())))
                        .toList());
    }

    public static ParaclinicalDetailResponse toDetail(ParaclinicalOrderDetail detail, List<MediaAttachment> attachments) {
        MedicalStaff technician = detail.getTechnician();
        return new ParaclinicalDetailResponse(
                detail.getDetailId(),
                detail.getService().getServiceCode(),
                detail.getService().getServiceName(),
                detail.getServiceType(),
                detail.getDetailStatus(),
                detail.getQuantitativeResult(),
                detail.getQualitativeConclusion(),
                detail.getStartedTime(),
                detail.getCompletedTime(),
                technician == null ? null : technician.getStaffId(),
                technician == null ? null : technician.getFullName(),
                attachments.stream().map(ParaclinicalMapper::toAttachment).toList(),
                Boolean.TRUE.equals(detail.getService().getRequiresMediaAttachment()));
    }

    public static WorklistItemResponse toWorklistItem(ParaclinicalOrderDetail detail) {
        ParaclinicalOrder order = detail.getOrder();
        Patient patient = order.getEncounter().getPatient();
        MedicalStaff doctor = order.getOrderedBy();
        MedicalStaff technician = detail.getTechnician();
        return new WorklistItemResponse(
                detail.getDetailId(),
                order.getOrderId(),
                detail.getService().getServiceCode(),
                detail.getService().getServiceName(),
                detail.getServiceType(),
                detail.getDetailStatus(),
                patient.getPatientId(),
                patient.getFullName(),
                order.getProvisionalDiagnosis(),
                doctor == null ? null : doctor.getStaffId(),
                doctor == null ? null : doctor.getFullName(),
                order.getOrderDateTime(),
                technician == null ? null : technician.getStaffId(),
                technician == null ? null : technician.getFullName(),
                detail.getStartedTime(),
                Boolean.TRUE.equals(detail.getService().getRequiresMediaAttachment()));
    }

    public static MediaAttachmentResponse toAttachment(MediaAttachment attachment) {
        return new MediaAttachmentResponse(
                attachment.getAttachmentId(),
                attachment.getOriginalFileName(),
                attachment.getMimeType(),
                attachment.getFileSizeBytes(),
                attachment.getUploadedAt(),
                attachment.getUploadedByStaff() == null ? null : attachment.getUploadedByStaff().getStaffId());
    }
}
