package com.hpms.dto.request.monitoring;

import com.hpms.constant.MonitoringConstants;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One bedside vital sign sheet (REQ-REC-01). Every measured value is optional: a missing one is stored as missing,
 * never as normal. A value that is sent must lie inside the physiological range, and a field outside it is reported
 * by name.
 *
 * @param inpatientId        inpatient record the sheet belongs to
 * @param measuredAt         when the values were measured (ThoiGianDo); not later than the clock of the server
 * @param temperature        degrees Celsius, one decimal
 * @param consciousnessLevel AVPU level, optional
 */
public record RecordVitalsRequest(
        @NotBlank String inpatientId,
        @NotNull Instant measuredAt,
        @Min(value = MonitoringConstants.PULSE_MIN, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        @Max(value = MonitoringConstants.PULSE_MAX, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        Integer pulseRate,
        @DecimalMin(value = MonitoringConstants.TEMPERATURE_MIN, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        @DecimalMax(value = MonitoringConstants.TEMPERATURE_MAX, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        @Digits(integer = 2, fraction = 1, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        BigDecimal temperature,
        @Min(value = MonitoringConstants.SYSTOLIC_MIN, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        @Max(value = MonitoringConstants.SYSTOLIC_MAX, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        Integer systolicBp,
        @Min(value = MonitoringConstants.DIASTOLIC_MIN, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        @Max(value = MonitoringConstants.DIASTOLIC_MAX, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        Integer diastolicBp,
        @Min(value = MonitoringConstants.RESPIRATORY_MIN, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        @Max(value = MonitoringConstants.RESPIRATORY_MAX, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        Integer respiratoryRate,
        @Min(value = MonitoringConstants.SPO2_MIN, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        @Max(value = MonitoringConstants.SPO2_MAX, message = MonitoringConstants.OUT_OF_RANGE_MESSAGE)
        Integer spo2,
        @Pattern(regexp = MonitoringConstants.CONSCIOUSNESS_PATTERN, message = "Mức độ tỉnh táo phải là A, V, P hoặc U")
        String consciousnessLevel,
        Boolean supplementalOxygen) {
}
