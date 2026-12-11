package com.hpms.dto.request.inpatient;

import com.hpms.constant.InpatientConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The bed a nurse gives to a patient who waits for one. */
public record AllocateBedRequest(
        @NotBlank(message = "Phải chọn giường")
        @Size(max = InpatientConstants.CODE_MAX_LENGTH, message = "Mã giường quá dài")
        String bedId
) {

    /** Trims the edges before validation. */
    public AllocateBedRequest {
        bedId = bedId == null ? null : bedId.strip();
    }
}
