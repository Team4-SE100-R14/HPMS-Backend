package com.hpms.dto.request.encounter;

import com.hpms.constant.ClinicalConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A clinical addendum (NoiDungBoSung) with the reason for adding it (LyDoBoSung).
 */
public record AddendumRequest(
        @NotBlank(message = "Nội dung phụ lục không được để trống")
        @Size(min = ClinicalConstants.ADDENDUM_CONTENT_MIN, max = ClinicalConstants.ADDENDUM_CONTENT_MAX,
                message = "Nội dung phụ lục phải từ " + ClinicalConstants.ADDENDUM_CONTENT_MIN + " đến "
                        + ClinicalConstants.ADDENDUM_CONTENT_MAX + " ký tự")
        String content,

        @NotBlank(message = "Lý do bổ sung không được để trống")
        @Size(min = ClinicalConstants.ADDENDUM_REASON_MIN, max = ClinicalConstants.ADDENDUM_REASON_MAX,
                message = "Lý do bổ sung phải từ " + ClinicalConstants.ADDENDUM_REASON_MIN + " đến "
                        + ClinicalConstants.ADDENDUM_REASON_MAX + " ký tự")
        String reason
) {
}
