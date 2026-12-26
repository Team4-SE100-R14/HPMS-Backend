package com.hpms.dto.response.department;

import java.util.List;

/**
 * Result of importing beds into a department from an Excel (.xlsx) or CSV spreadsheet.
 */
public record BulkBedImportResponse(
        String departmentCode,
        String departmentName,
        int totalRows,
        int createdCount,
        int failedCount,
        List<AdminBedResponse> createdBeds,
        List<RowError> errors
) {
    public record RowError(
            int rowNumber,
            String bedId,
            String roomNumber,
            String message
    ) {
    }
}
