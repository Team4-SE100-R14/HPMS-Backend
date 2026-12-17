package com.hpms.dto.request.analytics;

import com.hpms.enums.AiReportChannel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request body to create or update an AI executive report delivery recipient.
 */
public record AiReportRecipientRequest(
        @NotNull(message = "Channel is required (EMAIL or TELEGRAM)")
        AiReportChannel channel,

        @NotBlank(message = "Destination is required (email address or Telegram chat ID)")
        @Size(max = 255, message = "Destination must be at most 255 characters")
        String destination,

        @Size(max = 120, message = "Label must be at most 120 characters")
        String label,

        Boolean active
) {
}
