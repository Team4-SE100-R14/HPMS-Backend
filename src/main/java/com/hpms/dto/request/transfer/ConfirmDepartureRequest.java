package com.hpms.dto.request.transfer;

import com.hpms.constant.TransferConstants;
import com.hpms.util.TextUtil;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Confirms that the patient has left. The last two are required for an emergency, which the service checks because
 * only the form knows its urgency.
 *
 * @param formHandedOver     the form was given to the escort, the patient or the representative
 * @param finalCondition     the condition of the patient at the last check, 10 to 2000 characters
 * @param equipmentConfirmed the vehicle carries the emergency equipment and medicines
 */
public record ConfirmDepartureRequest(
        @NotNull(message = "Vui lòng xác nhận đã giao phiếu chuyển viện")
        @AssertTrue(message = "Vui lòng xác nhận đã giao phiếu chuyển viện")
        Boolean formHandedOver,
        @Size(min = TransferConstants.TEXT_MIN_LENGTH, max = TransferConstants.TEXT_MAX_LENGTH,
                message = "Kết quả kiểm tra cuối phải từ 10 đến 2000 ký tự")
        String finalCondition,
        Boolean equipmentConfirmed
) {

    /** Trims the edges before validation. */
    public ConfirmDepartureRequest {
        finalCondition = TextUtil.blankToNull(finalCondition);
    }
}
