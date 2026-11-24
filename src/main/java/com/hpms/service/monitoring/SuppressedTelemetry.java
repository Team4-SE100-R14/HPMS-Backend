package com.hpms.service.monitoring;

import com.hpms.service.monitoring.rule.ParameterReading;

import java.util.List;

/**
 * Parameters that breached a threshold but were held back by the cooldown. No alert is created for them; they are only
 * offered to the dashboard as a silent update, so a ward can still see the latest value (UC-REC-05.4.a).
 */
public record SuppressedTelemetry(String vitalsId, String inpatientId, String departmentCode,
                                  List<ParameterReading> parameters) {
}
