package com.hpms.dto.request.transfer;

import com.hpms.constant.TransferConstants;
import com.hpms.util.TextUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Why a transfer form is withdrawn. The edges are trimmed before the limits are checked.
 *
 * @param reason 5 to 255 characters
 */
public record CancelTransferRequest(
        @NotBlank(message = "Vui lòng nhập lý do hủy phiếu chuyển viện")
        @Size(min = TransferConstants.CANCEL_REASON_MIN_LENGTH, max = TransferConstants.CANCEL_REASON_MAX_LENGTH,
                message = "Lý do hủy phiếu phải từ 5 đến 255 ký tự")
        String reason
) {

    /** Trims the edges before validation. */
    public CancelTransferRequest {
        reason = TextUtil.blankToNull(reason);
    }
}
