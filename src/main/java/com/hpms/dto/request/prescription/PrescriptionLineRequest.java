package com.hpms.dto.request.prescription;

import com.hpms.constant.PrescriptionConstants;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * One line of a prescription as the doctor wrote it (UC-PRES-04.1.b, 04.1.c): which medication, how much, how it is
 * taken and for how many days. The edges of the texts are trimmed before they are checked.
 *
 * @param detailId            the line being kept, when the draft is saved again; empty for a line that is new. A saved line
 *                            that is not listed any more is removed
 * @param medicationId        the medication in the formulary ({@code TH-xxxx}); its active ingredient is read from the
 *                            formulary, never from the request
 * @param quantity            how many units are dispensed, a whole number above zero
 * @param dosageInstructions  the dosage, 2 to 255 characters
 * @param administrationRoute the route, 2 to 255 characters
 * @param usageFrequency      how and when it is taken, 2 to 255 characters
 * @param durationDays        for how many days, a whole number of at least 1
 */
public record PrescriptionLineRequest(
        @Size(max = 50, message = "Mã dòng thuốc không hợp lệ")
        String detailId,
        @NotBlank(message = "Vui lòng chọn thuốc")
        @Size(max = 50, message = "Mã thuốc không hợp lệ")
        String medicationId,
        @NotNull(message = "Vui lòng nhập số lượng")
        @Min(value = 1, message = "Số lượng phải là số nguyên lớn hơn 0")
        Integer quantity,
        @NotBlank(message = "Vui lòng nhập liều lượng")
        @Size(min = PrescriptionConstants.LINE_TEXT_MIN, max = PrescriptionConstants.LINE_TEXT_MAX,
                message = "Liều lượng phải từ 2 đến 255 ký tự")
        String dosageInstructions,
        @NotBlank(message = "Vui lòng nhập đường dùng")
        @Size(min = PrescriptionConstants.LINE_TEXT_MIN, max = PrescriptionConstants.LINE_TEXT_MAX,
                message = "Đường dùng phải từ 2 đến 255 ký tự")
        String administrationRoute,
        @NotBlank(message = "Vui lòng nhập cách dùng")
        @Size(min = PrescriptionConstants.LINE_TEXT_MIN, max = PrescriptionConstants.LINE_TEXT_MAX,
                message = "Cách dùng phải từ 2 đến 255 ký tự")
        String usageFrequency,
        @NotNull(message = "Vui lòng nhập thời gian dùng (số ngày)")
        @Min(value = 1, message = "Thời gian dùng phải là số ngày nguyên, tối thiểu 1")
        Integer durationDays
) {

    /** Trims the edges before validation. */
    public PrescriptionLineRequest {
        detailId = blankToNull(detailId);
        medicationId = strip(medicationId);
        dosageInstructions = strip(dosageInstructions);
        administrationRoute = strip(administrationRoute);
        usageFrequency = strip(usageFrequency);
    }

    private static String strip(String text) {
        return text == null ? null : text.strip();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
