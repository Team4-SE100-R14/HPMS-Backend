package com.hpms.service.monitoring;

import com.hpms.service.monitoring.rule.ParameterReading;

import java.time.Instant;
import java.util.List;

/**
 * A sheet was voided. {@code alertIds} are the alerts that came from it: they stay open and can still be taken over,
 * but the dashboard marks them as resting on a voided sheet. {@code currentVitalsId} is the newest sheet that is still
 * valid and {@code current} its levels, so the bed card shows those values instead of the voided ones; both are
 * null/empty when the patient has no valid sheet left.
 */
public record SheetVoidedNotification(String vitalsId, String inpatientId, BedLocation location, Instant voidedAt,
                                      List<String> alertIds, String currentVitalsId, Instant currentMeasuredAt,
                                      List<ParameterReading> current) {
}
