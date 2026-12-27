package com.hpms.dto.request.encounter;

import jakarta.validation.constraints.Pattern;

/**
 * Blood type (ABO) and Rh factor recorded on the patient's lifetime health record (D2-03).
 * Null clears or leaves the field unset; non-null values must match strict clinical enums.
 */
public record UpdateBloodProfileRequest(
        @Pattern(regexp = "^(A|B|AB|O)$", message = "Nhóm máu chỉ nhận một trong các giá trị: A, B, AB, O")
        String bloodType,

        @Pattern(regexp = "^(Rh\\+|Rh-)$", message = "Yếu tố Rh chỉ nhận giá trị: Rh+ hoặc Rh-")
        String rhFactor
) {
}
