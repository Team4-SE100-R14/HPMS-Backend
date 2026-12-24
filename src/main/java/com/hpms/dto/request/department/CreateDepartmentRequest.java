package com.hpms.dto.request.department;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Payload for creating a new hospital department.
 */
public record CreateDepartmentRequest(
        @NotBlank(message = "Mã khoa/phòng không được để trống")
        @Size(min = 2, max = 50, message = "Mã khoa/phòng phải từ 2 đến 50 ký tự")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$",
                message = "Mã khoa/phòng chỉ được chứa chữ cái, chữ số, dấu gạch dưới hoặc dấu gạch ngang")
        String departmentCode,

        @NotBlank(message = "Tên khoa/phòng không được để trống")
        @Size(max = 255, message = "Tên khoa/phòng không được vượt quá 255 ký tự")
        String departmentName,

        @NotBlank(message = "Loại khoa/phòng không được để trống")
        @Size(max = 50, message = "Loại khoa/phòng không được vượt quá 50 ký tự")
        String departmentType,

        Boolean hasBeds,

        Boolean isActive
) {
}
