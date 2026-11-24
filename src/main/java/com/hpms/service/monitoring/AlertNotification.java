package com.hpms.service.monitoring;

import com.hpms.enums.VitalLevel;
import com.hpms.service.monitoring.rule.ParameterReading;

import java.time.Instant;
import java.util.List;

/**
 * An alert that was stored and is to be pushed to the staff of the ward. {@code severity} is RED or YELLOW; a red alert
 * also asks for the patient to be moved up the queue ({@link #raisesPriority()}).
 */
public record AlertNotification(String alertId, String alertCode, VitalLevel severity, String vitalsId,
                                String inpatientId, String departmentCode, String patientLocation,
                                Instant detectedAt, List<ParameterReading> parameters) {

    public boolean raisesPriority() {
        return severity == VitalLevel.RED;
    }
}
