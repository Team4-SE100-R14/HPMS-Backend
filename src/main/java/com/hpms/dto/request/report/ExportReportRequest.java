package com.hpms.dto.request.report;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.hpms.enums.AgeGroup;
import com.hpms.enums.DdiSeverity;
import com.hpms.enums.ReportAggregation;
import com.hpms.enums.ReportFormat;
import com.hpms.enums.VitalParameter;
import com.hpms.enums.VitalResolution;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

/**
 * An export of a report (UC-REPORT-06): the format and the same filters the report itself takes. The server runs the
 * report again from these filters, so a file never holds data the caller did not get from the system. Each report
 * reads the fields it knows and checks them as its own endpoint does; the others are ignored.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ExportReportRequest(
        @NotNull ReportFormat format,
        LocalDate from,
        LocalDate to,
        ReportAggregation mode,
        String department,
        String gender,
        AgeGroup ageGroup,
        Integer top,
        String patientId,
        List<VitalParameter> parameters,
        VitalResolution resolution,
        List<DdiSeverity> severity,
        String doctorId,
        String medication,
        String actor,
        String actionType,
        String dataEntity,
        String targetId,
        String outcome
) {
}
