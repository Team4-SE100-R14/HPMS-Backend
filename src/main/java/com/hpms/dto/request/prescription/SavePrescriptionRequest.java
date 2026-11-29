package com.hpms.dto.request.prescription;

import com.hpms.constant.PrescriptionConstants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * The whole draft of a prescription as the doctor's screen holds it (UC-PRES-04.1.e): the instructions and every line.
 * The first save creates the prescription and the later ones replace its content with this, so a line the doctor
 * added, changed or removed on the screen is added, changed or removed in the database too.
 *
 * @param doctorInstructions what the doctor tells the patient (LoiDanBacSi), 0 to 500 characters; empty means none
 * @param lines              the lines of the draft, in the order the doctor wants them
 */
public record SavePrescriptionRequest(
        @Size(max = PrescriptionConstants.INSTRUCTIONS_MAX, message = "Lời dặn tối đa 500 ký tự")
        String doctorInstructions,
        @Size(max = PrescriptionConstants.MAX_LINES_PER_PRESCRIPTION, message = "Một đơn thuốc có tối đa 50 dòng thuốc")
        List<@Valid PrescriptionLineRequest> lines
) {

    /** Trims the instructions before validation. */
    public SavePrescriptionRequest {
        doctorInstructions = doctorInstructions == null || doctorInstructions.isBlank() ? null
                : doctorInstructions.strip();
    }
}
