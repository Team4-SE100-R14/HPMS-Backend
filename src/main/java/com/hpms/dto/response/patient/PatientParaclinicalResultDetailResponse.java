package com.hpms.dto.response.patient;

import java.time.Instant;
import java.util.List;

/**
 * One paraclinical result as the patient opens it: what was done, when, the numbers and the conclusion, and the
 * files attached. Files are described, never linked: a file is opened through its own call. A value that was not
 * recorded is {@code null} (a laboratory test has numbers, an imaging study usually only a conclusion).
 */
public record PatientParaclinicalResultDetailResponse(
        String detailId,
        String orderId,
        String serviceName,
        String serviceType,
        Instant completedAt,
        String status,
        String encounterId,
        String orderedBy,
        String quantitativeResult,
        String qualitativeConclusion,
        List<Attachment> attachments
) {

    public record Attachment(String attachmentId, String fileName, String mimeType, long sizeBytes) {
    }
}
