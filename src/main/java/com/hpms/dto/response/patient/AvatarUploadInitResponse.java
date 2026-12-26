package com.hpms.dto.response.patient;

/** Signed S3 single-upload instructions for a patient profile avatar. */
public record AvatarUploadInitResponse(
        String objectKey,
        String uploadUrl,
        String contentType,
        long maxSizeBytes
) {
}
