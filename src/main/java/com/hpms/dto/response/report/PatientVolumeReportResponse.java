package com.hpms.dto.response.report;

import com.hpms.enums.ReportAggregation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * UC-REPORT-01A: unique patients, age and gender mix, how the visits ended, and the figures by period. When
 * {@code empty} is true nothing was recorded in the period and the lists are empty.
 *
 * @param outcomes completed visits by {@code EncounterDisposition} name plus {@code UNCLASSIFIED}
 */
public record PatientVolumeReportResponse(
        LocalDate from,
        LocalDate to,
        ReportAggregation mode,
        Instant generatedAt,
        boolean empty,
        long uniquePatients,
        long outpatientVisits,
        long inpatientAdmissions,
        List<LabelCount> ageGroups,
        List<LabelCount> genders,
        List<LabelCount> outcomes,
        List<PeriodCount> periods
) {

    public record LabelCount(String label, long count) {
    }

    /** {@code period} is {@code YYYY-MM} or {@code YYYY}; {@code intakes} counts visits and admissions. */
    public record PeriodCount(String period, long uniquePatients, long intakes) {
    }
}
