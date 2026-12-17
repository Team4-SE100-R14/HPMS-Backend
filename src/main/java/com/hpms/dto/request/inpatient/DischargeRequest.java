package com.hpms.dto.request.inpatient;

import com.hpms.constant.InpatientConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * What the doctor in charge writes when the patient leaves. The edges of every text are trimmed before the limits are
 * checked, so a text made of spaces does not pass.
 *
 * @param conclusion           the conclusion of the treatment, 10 to 2000 characters
 * @param dischargeCondition   the condition of the patient when leaving, 10 to 2000 characters
 * @param followUpInstructions the instructions for care after discharge, 10 to 2000 characters
 */
public record DischargeRequest(
        @NotBlank(message = "Vui lòng nhập kết luận điều trị")
        @Size(min = InpatientConstants.DISCHARGE_TEXT_MIN_LENGTH, max = InpatientConstants.DISCHARGE_TEXT_MAX_LENGTH,
                message = "Kết luận điều trị phải từ 10 đến 2000 ký tự")
        String conclusion,
        @NotBlank(message = "Vui lòng nhập tình trạng bệnh nhân khi xuất viện")
        @Size(min = InpatientConstants.DISCHARGE_TEXT_MIN_LENGTH, max = InpatientConstants.DISCHARGE_TEXT_MAX_LENGTH,
                message = "Tình trạng khi xuất viện phải từ 10 đến 2000 ký tự")
        String dischargeCondition,
        @NotBlank(message = "Vui lòng nhập hướng dẫn theo dõi sau xuất viện")
        @Size(min = InpatientConstants.DISCHARGE_TEXT_MIN_LENGTH, max = InpatientConstants.DISCHARGE_TEXT_MAX_LENGTH,
                message = "Hướng dẫn sau xuất viện phải từ 10 đến 2000 ký tự")
        String followUpInstructions
) {

    /** Trims the edges before validation. */
    public DischargeRequest {
        conclusion = conclusion == null ? null : conclusion.strip();
        dischargeCondition = dischargeCondition == null ? null : dischargeCondition.strip();
        followUpInstructions = followUpInstructions == null ? null : followUpInstructions.strip();
    }
}
