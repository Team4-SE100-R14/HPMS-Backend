package com.hpms.enums;

/**
 * The six measured vital sign parameters. The name is stored in {@code vital_threshold_config.parameter_name} and,
 * for a breach, in {@code medical_alert_parameter.parameter_name}.
 */
public enum VitalParameter {
    RESPIRATORY_RATE,
    SPO2,
    PULSE_RATE,
    SYSTOLIC_BP,
    DIASTOLIC_BP,
    TEMPERATURE
}
