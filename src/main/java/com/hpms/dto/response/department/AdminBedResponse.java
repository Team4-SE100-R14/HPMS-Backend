package com.hpms.dto.response.department;

import java.time.Instant;

/**
 * Administrative representation of a physical hospital bed.
 */
public record AdminBedResponse(
        String bedId,
        String roomNumber,
        String departmentCode,
        String departmentName,
        String bedStatus,
        Instant createdAt,
        Instant updatedAt
) {
}
