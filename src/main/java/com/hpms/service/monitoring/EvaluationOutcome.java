package com.hpms.service.monitoring;

import com.hpms.enums.VitalAssessment;
import com.hpms.service.monitoring.rule.ParameterReading;

import java.time.Instant;
import java.util.List;

/**
 * What the evaluation of one sheet came to. {@code alert} is set only when an alert was stored; {@code suppressed}
 * holds the breaching parameters that the cooldown held back; {@code readings} are all six parameters with their level.
 */
public record EvaluationOutcome(String vitalsId, String inpatientId, Disposition disposition,
                                VitalAssessment assessment, AlertNotification alert,
                                List<ParameterReading> suppressed, BedLocation location, Instant measuredAt,
                                List<ParameterReading> readings) {

    public enum Disposition {
        /** Classified and judged by the rules. */
        EVALUATED,
        /** Measured before a sheet that was already charted: its levels are kept, but it raises nothing. */
        BACKFILLED,
        /** Not evaluated: already done, voided, or the patient is no longer under treatment. */
        SKIPPED
    }

    public static EvaluationOutcome skipped(String vitalsId, String inpatientId) {
        return new EvaluationOutcome(vitalsId, inpatientId, Disposition.SKIPPED, null, null, List.of(), null, null,
                List.of());
    }
}
