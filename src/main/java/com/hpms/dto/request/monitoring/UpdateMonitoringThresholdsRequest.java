package com.hpms.dto.request.monitoring;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * Payload sent by Facility Admin to update SPTT vital-sign alert thresholds and monitoring policy settings.
 */
public record UpdateMonitoringThresholdsRequest(
        @NotEmpty(message = "Danh sách ngưỡng sinh hiệu không được để trống")
        @Valid
        List<ParameterThresholdInput> parameters,

        @NotNull(message = "Số chỉ số mức Vàng không được để trống")
        @Min(value = 1, message = "Số chỉ số mức Vàng phải từ 1 đến 6")
        @Max(value = 6, message = "Số chỉ số mức Vàng phải từ 1 đến 6")
        Integer yellowParameterCount,

        @NotNull(message = "Thời gian nén cảnh báo không được để trống")
        @Min(value = 1, message = "Thời gian nén cảnh báo phải từ 1 đến 1440 phút")
        @Max(value = 1440, message = "Thời gian nén cảnh báo phải từ 1 đến 1440 phút")
        Integer alertSuppressionMinutes
) {

    public record ParameterThresholdInput(
            @NotBlank(message = "Tên thông số sinh hiệu không được để trống")
            String parameterName,
            BigDecimal redLowMax,
            BigDecimal yellowLowMax,
            BigDecimal yellowHighMin,
            BigDecimal redHighMin
    ) {
    }
}
