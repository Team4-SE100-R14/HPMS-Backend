package com.hpms.dto.request.patient;

import com.hpms.enums.PiiField;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * The masked values of their own profile a patient wants to see in full, in one call. Only the attributes the profile
 * shows masked can be asked for: the citizen ID, the phone number and the emergency contact's phone number.
 */
public record OwnUnmaskRequest(
        @NotEmpty(message = "Vui lòng chọn thông tin cần xem")
        @Size(max = 3, message = "Chỉ được chọn tối đa 3 thông tin")
        List<@NotNull(message = "Thông tin cần xem không được để trống") PiiField> attributes
) {
}
