package com.hpms.dto.response.paraclinical;

import java.time.Instant;
import java.util.List;

/** A paraclinical order of an encounter with all its service lines. */
public record ParaclinicalOrderResponse(
        String orderId,
        String encounterId,
        String provisionalDiagnosis,
        String status,
        Instant orderedAt,
        String orderedByStaffId,
        String orderedByName,
        List<ParaclinicalDetailResponse> details) {
}
