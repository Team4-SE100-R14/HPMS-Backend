package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * One addendum of a locked encounter. An addendum is locked from the moment it is saved.
 */
public record AddendumResponse(
        String addendumId,
        String encounterId,
        String content,
        String reason,
        Instant createdAt,
        String createdByStaffId,
        String createdByName,
        boolean locked
) {
}
