package com.hpms.service.monitoring.rule;

import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** One parameter of a sheet with the level it was classified at; {@code value} is null when it was not measured. */
public record ParameterReading(VitalParameter parameter, BigDecimal value, VitalLevel level) {

    /** The value as shown to staff: temperature keeps its decimal, the other parameters are whole numbers. */
    public String displayValue() {
        if (value == null) {
            return null;
        }
        int scale = parameter == VitalParameter.TEMPERATURE ? 1 : 0;
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }
}
