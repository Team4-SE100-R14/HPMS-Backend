package com.hpms.dto.response.department;

/**
 * Representation of a hospital department for catalog dropdowns and admin configuration screens.
 */
public record DepartmentResponse(
        String departmentCode,
        String departmentName,
        String departmentType,
        boolean hasBeds,
        boolean isActive,
        long staffCount,
        long bedCount
) {
}
