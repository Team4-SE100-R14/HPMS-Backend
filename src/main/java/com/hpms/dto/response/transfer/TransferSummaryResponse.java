package com.hpms.dto.response.transfer;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A transfer form without the identity of the patient or any clinical text.
 *
 * @param validUntil last day the form stands for the health insurance; empty for a patient without insurance
 */
public record TransferSummaryResponse(
        String transferId,
        String encounterId,
        String status,
        String destinationName,
        String urgency,
        String reason,
        Instant signedAt,
        LocalDate validUntil,
        String cancelReason,
        Instant cancelledAt,
        Instant departedAt
) {
}
