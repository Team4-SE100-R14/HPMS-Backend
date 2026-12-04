package com.hpms.dto.request.monitoring;

import com.hpms.constant.MonitoringConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Why a sheet is voided. The reason is kept with the sheet and in the audit log, so it must say what was wrong, not
 * name the patient or give an identity number. Its length is checked again after the surrounding blanks are removed.
 */
public record VoidVitalsRequest(
        @NotBlank(message = "Phải nêu lý do hủy phiếu")
        @Size(max = MonitoringConstants.MAX_VOID_REASON_LENGTH,
                message = "Lý do hủy không được dài quá " + MonitoringConstants.MAX_VOID_REASON_LENGTH + " ký tự")
        String reason) {
}
