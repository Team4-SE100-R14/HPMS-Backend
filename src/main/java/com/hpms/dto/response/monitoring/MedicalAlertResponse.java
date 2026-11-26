package com.hpms.dto.response.monitoring;

import java.time.Instant;
import java.util.List;

/** An alert as the alert desk lists it: who, where, what breached, and who took it over. */
public record MedicalAlertResponse(String alertId, String alertCode, String severity, String status,
                                   String vitalsId, String inpatientId, String patientCode, String patientName,
                                   String department, String location, Instant detectedAt, Long eventSequence,
                                   Instant acknowledgedAt, String acknowledgedByStaffId,
                                   List<AlertEvent.Parameter> parameters) {
}
