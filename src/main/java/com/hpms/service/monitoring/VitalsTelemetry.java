package com.hpms.service.monitoring;

import com.hpms.service.monitoring.rule.ParameterReading;

import java.time.Instant;
import java.util.List;

/**
 * The latest values of a patient, offered to the ward dashboard as a silent update (UC-REC-05.4.a): it refreshes the
 * numbers and opens no banner. It is sent for every valid sheet; {@code suppressed} names the parameters that breached
 * a threshold but were held back by the cooldown, so the dashboard can still show them as out of range.
 */
public record VitalsTelemetry(String vitalsId, String inpatientId, BedLocation location, Instant measuredAt,
                              List<ParameterReading> readings, List<ParameterReading> suppressed) {
}
