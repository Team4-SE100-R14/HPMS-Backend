package com.hpms.dto.response.analytics;

import com.hpms.enums.AiReportChannel;

import java.time.Instant;

/**
 * Configured AI executive report delivery recipient.
 */
public record AiReportRecipientResponse(
        String recipientId,
        AiReportChannel channel,
        String destination,
        String label,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
}
