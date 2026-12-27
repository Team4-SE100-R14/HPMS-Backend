package com.hpms.dto.response.monitoring;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Current SPTT vital-sign alert thresholds and policy settings exposed to Facility Admin (D7-03).
 */
public record MonitoringThresholdConfigResponse(
        List<ParameterThreshold> parameters,
        int yellowParameterCount,
        int alertSuppressionMinutes
) {

    public record ParameterThreshold(
            String parameterName,
            String unit,
            BigDecimal physiologicalMin,
            BigDecimal physiologicalMax,
            boolean supportsUpperBound,
            BigDecimal redLowMax,
            BigDecimal yellowLowMax,
            BigDecimal yellowHighMin,
            BigDecimal redHighMin,
            Instant updatedAt
    ) {
    }
}
