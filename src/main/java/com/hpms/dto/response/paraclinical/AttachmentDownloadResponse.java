package com.hpms.dto.response.paraclinical;

/** A short-lived signed URL to view an attached file in the browser. Never stored: ask again when it expires. */
public record AttachmentDownloadResponse(
        String url,
        String fileName,
        String mimeType,
        long expiresInSeconds) {
}
