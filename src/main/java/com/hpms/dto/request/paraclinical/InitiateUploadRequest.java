package com.hpms.dto.request.paraclinical;

import com.hpms.constant.ParaclinicalConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * The technician announces a file before sending it, so the backend can refuse a wrong type or size without any
 * bytes being sent, and sign the right upload URLs.
 *
 * @param fileName    the name on the technician's computer; kept for display only, the stored name is generated
 * @param contentType MIME type of the file: {@code application/pdf}, {@code image/jpeg}, {@code image/png} or
 *                    {@code application/dicom}
 * @param sizeBytes   exact size of the file in bytes
 */
public record InitiateUploadRequest(
        @NotBlank(message = "Tên tệp không được để trống")
        @Size(max = ParaclinicalConstants.FILE_NAME_MAX, message = "Tên tệp tối đa 255 ký tự")
        String fileName,

        @NotBlank(message = "Phải khai báo loại tệp")
        @Size(max = 100, message = "Loại tệp không hợp lệ")
        String contentType,

        @Positive(message = "Dung lượng tệp phải lớn hơn 0")
        long sizeBytes) {
}
