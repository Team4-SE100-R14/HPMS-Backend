package com.hpms.dto.response.report;

import tools.jackson.databind.JsonNode;

/**
 * An audit entry with its change diff, sanitised: secrets and identity numbers are masked. {@code changeDiff} is
 * null when none was recorded; nothing is inferred in its place.
 */
public record AuditLogDetail(AuditLogItem entry, JsonNode changeDiff) {
}
