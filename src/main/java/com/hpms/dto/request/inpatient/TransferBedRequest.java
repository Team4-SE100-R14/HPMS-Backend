package com.hpms.dto.request.inpatient;

import com.hpms.constant.InpatientConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The bed a patient is moved to and why. The edges of both are trimmed before the limits are checked, so a reason
 * made of spaces does not pass the minimum length.
 *
 * @param targetBedId the bed the patient is moved to
 * @param reason      why the patient is moved, 5 to 255 characters
 */
public record TransferBedRequest(
        @NotBlank(message = "Phải chọn giường đích")
        @Size(max = InpatientConstants.CODE_MAX_LENGTH, message = "Mã giường quá dài")
        String targetBedId,
        @NotBlank(message = "Phải nhập lý do chuyển giường")
        @Size(min = InpatientConstants.TRANSFER_REASON_MIN_LENGTH, max = InpatientConstants.TRANSFER_REASON_MAX_LENGTH,
                message = "Lý do chuyển giường phải từ 5 đến 255 ký tự")
        String reason
) {

    /** Trims the edges before validation. */
    public TransferBedRequest {
        targetBedId = targetBedId == null ? null : targetBedId.strip();
        reason = reason == null ? null : reason.strip();
    }
}
