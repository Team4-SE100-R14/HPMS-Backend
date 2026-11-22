package com.hpms.dto.response.paraclinical;

import java.time.Instant;

/** A file attached to a service line. The file itself is fetched through a short-lived signed URL, never inline. */
public record MediaAttachmentResponse(
        String attachmentId,
        String fileName,
        String mimeType,
        long sizeBytes,
        Instant uploadedAt,
        String uploadedByStaffId) {
}
