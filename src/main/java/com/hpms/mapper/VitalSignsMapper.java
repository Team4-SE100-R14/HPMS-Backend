package com.hpms.mapper;

import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.entity.monitoring.VitalSignsRecord;
import com.hpms.enums.VitalParameter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Maps vital sign entities to response records so no entity leaves the service layer. */
public final class VitalSignsMapper {

    private VitalSignsMapper() {
    }

    public static VitalSignsResponse toResponse(VitalSignsRecord sheet) {
        return new VitalSignsResponse(
                sheet.getVitalsId(),
                sheet.getVitalsCode(),
                sheet.getInpatientRecord() == null ? null : sheet.getInpatientRecord().getInpatientId(),
                sheet.getRecordedDateTime(),
                sheet.getCreatedAt(),
                sheet.getRecordedBy() == null ? null : sheet.getRecordedBy().getStaffId(),
                sheet.getPulseRate(),
                sheet.getTemperature(),
                sheet.getSystolicBp(),
                sheet.getDiastolicBp(),
                sheet.getRespiratoryRate(),
                sheet.getSpo2(),
                sheet.getConsciousnessLevel(),
                Boolean.TRUE.equals(sheet.getSupplementalOxygen()),
                sheet.getCompletenessStatus(),
                missingParameters(sheet).stream().map(VitalParameter::name).toList(),
                sheet.getVoidedAt() != null,
                sheet.getVoidedAt(),
                sheet.getVoidedBy() == null ? null : sheet.getVoidedBy().getStaffId(),
                sheet.getVoidReason());
    }

    /** The measured value of one parameter, or null when it was not measured. */
    public static BigDecimal valueOf(VitalSignsRecord sheet, VitalParameter parameter) {
        return switch (parameter) {
            case RESPIRATORY_RATE -> whole(sheet.getRespiratoryRate());
            case SPO2 -> whole(sheet.getSpo2());
            case PULSE_RATE -> whole(sheet.getPulseRate());
            case SYSTOLIC_BP -> whole(sheet.getSystolicBp());
            case DIASTOLIC_BP -> whole(sheet.getDiastolicBp());
            case TEMPERATURE -> sheet.getTemperature();
        };
    }

    private static BigDecimal whole(Integer value) {
        return value == null ? null : BigDecimal.valueOf(value);
    }

    /** The parameters of a sheet that were not measured, in a fixed order. */
    public static List<VitalParameter> missingParameters(VitalSignsRecord sheet) {
        List<VitalParameter> missing = new ArrayList<>();
        if (sheet.getRespiratoryRate() == null) {
            missing.add(VitalParameter.RESPIRATORY_RATE);
        }
        if (sheet.getSpo2() == null) {
            missing.add(VitalParameter.SPO2);
        }
        if (sheet.getPulseRate() == null) {
            missing.add(VitalParameter.PULSE_RATE);
        }
        if (sheet.getSystolicBp() == null) {
            missing.add(VitalParameter.SYSTOLIC_BP);
        }
        if (sheet.getDiastolicBp() == null) {
            missing.add(VitalParameter.DIASTOLIC_BP);
        }
        if (sheet.getTemperature() == null) {
            missing.add(VitalParameter.TEMPERATURE);
        }
        return missing;
    }
}
