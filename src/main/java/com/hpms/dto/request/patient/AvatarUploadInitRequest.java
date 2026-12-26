package com.hpms.dto.request.patient;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/** Request for a signed single-PUT S3 URL to upload a patient profile avatar image. */
public record AvatarUploadInitRequest(
        @NotBlank(message = "Loại tệp không được để trống")
        String contentType,
        @Positive(message = "Kích thước tệp phải lớn hơn 0")
        long sizeBytes
) {
}
