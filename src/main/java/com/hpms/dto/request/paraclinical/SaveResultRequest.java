package com.hpms.dto.request.paraclinical;

import com.hpms.constant.ParaclinicalConstants;
import jakarta.validation.constraints.Size;

/**
 * The technician's result of one service line (REQ-PARAC-03). At least one of the two must hold text; that rule is
 * checked by the service, which also treats a blank text as missing.
 *
 * @param quantitativeResult measured values with units and reference ranges, mostly for laboratory services
 * @param qualitativeConclusion the professional description and conclusion, mostly for imaging services
 */
public record SaveResultRequest(
        @Size(max = ParaclinicalConstants.RESULT_TEXT_MAX, message = "Kết quả định lượng tối đa 2000 ký tự")
        String quantitativeResult,

        @Size(max = ParaclinicalConstants.RESULT_TEXT_MAX, message = "Kết luận mô tả tối đa 2000 ký tự")
        String qualitativeConclusion) {
}
