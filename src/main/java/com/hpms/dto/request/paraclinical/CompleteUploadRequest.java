package com.hpms.dto.request.paraclinical;

import com.hpms.constant.ParaclinicalConstants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * The browser reports that it has sent the whole file; the backend now checks what is in the store before it accepts
 * the file as an attachment.
 *
 * @param key              the key returned when the upload was initiated
 * @param originalFileName the name of the file on the technician's computer, for display
 * @param uploadId         the upload id returned for a multipart upload; null for a single request upload
 * @param parts            for a multipart upload, every part with the ETag S3 returned for it; ignored otherwise
 */
public record CompleteUploadRequest(
        @NotBlank(message = "Thiếu mã tệp tải lên")
        @Size(max = 500, message = "Mã tệp tải lên không hợp lệ")
        String key,

        @NotBlank(message = "Tên tệp không được để trống")
        @Size(max = ParaclinicalConstants.FILE_NAME_MAX, message = "Tên tệp tối đa 255 ký tự")
        String originalFileName,

        @Size(max = 500, message = "Mã phiên tải lên không hợp lệ")
        String uploadId,

        @Size(max = ParaclinicalConstants.MAX_UPLOAD_PARTS, message = "Quá nhiều phần tải lên")
        List<@Valid UploadedPartRequest> parts) {

    /** One uploaded part as the browser got it back from S3. */
    public record UploadedPartRequest(
            int partNumber,

            @NotBlank(message = "Thiếu ETag của phần tải lên")
            @Size(max = 200, message = "ETag không hợp lệ")
            String eTag) {
    }
}
