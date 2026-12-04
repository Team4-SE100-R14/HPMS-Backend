package com.hpms.dto.response.report;

import java.time.Instant;

/**
 * One line of the audit trail (UC-REPORT-05). {@code actorUserId} is null for an event with no known user (a failed
 * sign-in with an unknown name); {@code hasDetail} says whether a change diff was recorded.
 */
public record AuditLogItem(
        String logId,
        Instant timestamp,
        String actorUserId,
        String actorUsername,
        String actorStaffId,
        String actionType,
        String dataEntity,
        String targetId,
        String outcome,
        boolean hasDetail
) {
}
