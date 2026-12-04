package com.hpms.service.monitoring.rule;

import com.hpms.enums.VitalLevel;

import java.math.BigDecimal;

/**
 * The thresholds of one parameter. A value is Red at or below {@code redLowMax} or at or above {@code redHighMin},
 * Yellow at or below {@code yellowLowMax} or at or above {@code yellowHighMin} (and not Red), otherwise Normal.
 * A bound that is {@code null} is not used, so SpO2 has no upper limit.
 */
public record ThresholdBand(BigDecimal redLowMax, BigDecimal yellowLowMax, BigDecimal yellowHighMin,
                            BigDecimal redHighMin) {

    public VitalLevel classify(BigDecimal value) {
        if (atOrBelow(value, redLowMax) || atOrAbove(value, redHighMin)) {
            return VitalLevel.RED;
        }
        if (atOrBelow(value, yellowLowMax) || atOrAbove(value, yellowHighMin)) {
            return VitalLevel.YELLOW;
        }
        return VitalLevel.NORMAL;
    }

    private static boolean atOrBelow(BigDecimal value, BigDecimal bound) {
        return bound != null && value.compareTo(bound) <= 0;
    }

    private static boolean atOrAbove(BigDecimal value, BigDecimal bound) {
        return bound != null && value.compareTo(bound) >= 0;
    }
}
