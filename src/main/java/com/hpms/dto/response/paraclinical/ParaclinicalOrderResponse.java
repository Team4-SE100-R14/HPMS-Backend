package com.hpms.dto.response.paraclinical;

import java.time.Instant;
import java.util.List;

/**
 * A paraclinical order of an encounter with all its service lines. {@code acknowledgedAt} is null while the order is
 * open: its results may be in, but the doctor has not confirmed reading them yet, and the encounter still waits.
 */
public record ParaclinicalOrderResponse(
        String orderId,
        String encounterId,
        String provisionalDiagnosis,
        String status,
        Instant orderedAt,
        String orderedByStaffId,
        String orderedByName,
        Instant acknowledgedAt,
        String acknowledgedByStaffId,
        List<ParaclinicalDetailResponse> details) {
}
