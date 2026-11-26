package com.hpms.dto.response.monitoring;

import java.time.Instant;
import java.util.List;

/**
 * An alert as the alert desk lists it: who, where, what breached, and who took it over. {@code sourceVoided} says the
 * sheet it came from was voided afterwards; the alert stays open and can still be taken over.
 */
public record MedicalAlertResponse(String alertId, String alertCode, String severity, String status,
                                   String vitalsId, String inpatientId, String patientCode, String patientName,
                                   String department, String location, Instant detectedAt, Long eventSequence,
                                   Instant acknowledgedAt, String acknowledgedByStaffId,
                                   List<AlertEvent.Parameter> parameters, boolean sourceVoided) {
}
