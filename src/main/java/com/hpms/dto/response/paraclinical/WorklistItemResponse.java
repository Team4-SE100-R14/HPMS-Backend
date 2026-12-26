package com.hpms.dto.response.paraclinical;

import java.time.Instant;

/**
 * One service line in a technician's worklist (REQ-PARAC-02): what to do, for whom, ordered by whom and why.
 */
public record WorklistItemResponse(
        String detailId,
        String orderId,
        String serviceCode,
        String serviceName,
        String serviceType,
        String status,
        String patientId,
        String patientName,
        String provisionalDiagnosis,
        String orderedByStaffId,
        String orderedByName,
        Instant orderedAt,
        String technicianId,
        String technicianName,
        Instant startedTime,
        boolean requiresMediaAttachment) {

    public WorklistItemResponse(
            String detailId,
            String orderId,
            String serviceCode,
            String serviceName,
            String serviceType,
            String status,
            String patientId,
            String patientName,
            String provisionalDiagnosis,
            String orderedByStaffId,
            String orderedByName,
            Instant orderedAt,
            String technicianId,
            String technicianName,
            Instant startedTime) {
        this(detailId, orderId, serviceCode, serviceName, serviceType, status, patientId, patientName,
                provisionalDiagnosis, orderedByStaffId, orderedByName, orderedAt, technicianId, technicianName,
                startedTime, false);
    }
}
