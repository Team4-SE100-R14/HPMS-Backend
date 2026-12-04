package com.hpms.service.monitoring;

import java.time.Instant;

/** An alert that a nurse or doctor has taken over; the other screens of the ward can close its banner. */
public record AlertAcknowledgement(String alertId, String alertCode, String departmentCode, Instant acknowledgedAt,
                                   String acknowledgedByStaffId) {
}
