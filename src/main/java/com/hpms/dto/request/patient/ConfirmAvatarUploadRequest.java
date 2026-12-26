package com.hpms.dto.request.patient;

import jakarta.validation.constraints.NotBlank;

/** Confirms a patient avatar image has been uploaded to the S3 object key issued by {@code upload-url}. */
public record ConfirmAvatarUploadRequest(
        @NotBlank(message = "Mã đối tượng ảnh đại diện không được để trống")
        String objectKey
) {
}
