package com.hpms.dto.request.paraclinical;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The browser gives up on a multipart upload (the user cancelled or the network failed). */
public record AbortUploadRequest(
        @NotBlank(message = "Thiếu mã tệp tải lên")
        @Size(max = 500, message = "Mã tệp tải lên không hợp lệ")
        String key,

        @NotBlank(message = "Thiếu mã phiên tải lên")
        @Size(max = 500, message = "Mã phiên tải lên không hợp lệ")
        String uploadId) {
}
