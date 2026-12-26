package com.hpms.dto.response.paraclinical;

import java.time.Instant;
import java.util.List;

/** One ordered service with its progress, its result and its files. */
public record ParaclinicalDetailResponse(
        String detailId,
        String serviceCode,
        String serviceName,
        String serviceType,
        String status,
        String quantitativeResult,
        String qualitativeConclusion,
        Instant startedTime,
        Instant completedTime,
        String technicianId,
        String technicianName,
        List<MediaAttachmentResponse> attachments,
        boolean requiresMediaAttachment) {

    public ParaclinicalDetailResponse(
            String detailId,
            String serviceCode,
            String serviceName,
            String serviceType,
            String status,
            String quantitativeResult,
            String qualitativeConclusion,
            Instant startedTime,
            Instant completedTime,
            String technicianId,
            String technicianName,
            List<MediaAttachmentResponse> attachments) {
        this(detailId, serviceCode, serviceName, serviceType, status, quantitativeResult, qualitativeConclusion,
                startedTime, completedTime, technicianId, technicianName, attachments, false);
    }
}
