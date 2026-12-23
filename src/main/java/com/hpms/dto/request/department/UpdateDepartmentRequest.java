package com.hpms.dto.request.department;

import jakarta.validation.constraints.Size;

/**
 * Partial or full update payload for an existing hospital department.
 */
public record UpdateDepartmentRequest(
        @Size(max = 255, message = "Tên khoa/phòng không được vượt quá 255 ký tự")
        String departmentName,

        @Size(max = 50, message = "Loại khoa/phòng không được vượt quá 50 ký tự")
        String departmentType,

        Boolean hasBeds,

        Boolean isActive
) {
}
