package com.hpms.dto.response.monitoring;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * A stored vital sign sheet. {@code completeness} is COMPLETE or INCOMPLETE_VITAL_SIGNS and
 * {@code missingParameters} names the values that were not measured. A voided sheet keeps its values (it is never
 * edited or deleted) and says who voided it, when and why.
 */
public record VitalSignsResponse(
        String vitalsId,
        String vitalsCode,
        String inpatientId,
        Instant measuredAt,
        Instant recordedAt,
        String recordedByStaffId,
        Integer pulseRate,
        BigDecimal temperature,
        Integer systolicBp,
        Integer diastolicBp,
        Integer respiratoryRate,
        Integer spo2,
        String consciousnessLevel,
        boolean supplementalOxygen,
        String completeness,
        List<String> missingParameters,
        boolean voided,
        Instant voidedAt,
        String voidedByStaffId,
        String voidReason) {
}
