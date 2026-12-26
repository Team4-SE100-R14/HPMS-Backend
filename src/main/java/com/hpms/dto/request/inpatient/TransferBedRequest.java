package com.hpms.dto.request.inpatient;

import com.hpms.constant.InpatientConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The bed a patient is moved to and why, optionally paired with the source bed the staff member expects the patient
 * to currently occupy. When {@code sourceBedId} is supplied and another transfer has already moved the patient away
 * from that bed, the service refuses the stale request with a conflict instead of chaining a second hop.
 *
 * @param sourceBedId optional expected current bed of the patient (blank is treated as omitted)
 * @param targetBedId the bed the patient is moved to
 * @param reason      why the patient is moved, 5 to 255 characters
 */
public record TransferBedRequest(
        @Size(max = InpatientConstants.CODE_MAX_LENGTH, message = "Mã giường nguồn quá dài")
        String sourceBedId,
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
        sourceBedId = (sourceBedId == null || sourceBedId.isBlank()) ? null : sourceBedId.strip();
        targetBedId = targetBedId == null ? null : targetBedId.strip();
        reason = reason == null ? null : reason.strip();
    }

    public TransferBedRequest(String targetBedId, String reason) {
        this(null, targetBedId, reason);
    }
}
