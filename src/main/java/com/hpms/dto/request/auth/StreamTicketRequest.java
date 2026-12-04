package com.hpms.dto.request.auth;

import com.hpms.enums.StreamType;
import jakarta.validation.constraints.NotNull;

/** Which stream the ticket is for. */
public record StreamTicketRequest(@NotNull StreamType stream) {
}
