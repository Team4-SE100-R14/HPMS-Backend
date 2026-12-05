package com.hpms.dto.response.analytics;

import java.util.List;

/**
 * De-identified, aggregated metrics of one month of the monthly AI report (UC-REPORT-07).
 * It contains no patient identifier: every figure is a hospital-level count or rate.
 *
 * @param reportMonth               {@code YYYY-MM}
 * @param totalOutpatientVisits     every outpatient encounter of the month
 * @param emergencyVisits           encounters triaged as {@code EMERGENCY}
 * @param nonEmergencyVisits        encounters triaged as {@code NON_EMERGENCY}
 * @param dispositions              how the completed outpatient visits ended
 * @param totalInpatientAdmissions  inpatient records admitted in the month
 * @param totalInpatientDischarges  inpatient records discharged in the month
 * @param bedOccupancyRate          occupied bed-days over usable bed-days, in percent; null when there is no bed
 * @param averageLengthOfStayDays   mean stay of the records discharged in the month; null when there is none
 * @param bedMaintenanceEvents      beds moved into maintenance during the month
 * @param topDiseases               the most frequent ICD-10 codes of the month
 * @param totalLockedPrescriptions  prescriptions locked during the month
 * @param safetyOverrideCount       locked prescriptions whose latest check was a moderate warning overridden with a
 *                                  clinical justification
 */
public record MonthlyMetricsResponse(
        String reportMonth,
        long totalOutpatientVisits,
        long emergencyVisits,
        long nonEmergencyVisits,
        DispositionBreakdown dispositions,
        long totalInpatientAdmissions,
        long totalInpatientDischarges,
        Double bedOccupancyRate,
        Double averageLengthOfStayDays,
        long bedMaintenanceEvents,
        List<TopDiseaseMetric> topDiseases,
        long totalLockedPrescriptions,
        long safetyOverrideCount
) {

    /** How the completed visits of the month ended ({@code EncounterDisposition}). */
    public record DispositionBreakdown(
            long dischargedHomeWithPrescription,
            long admittedToInpatient,
            long transferredToAnotherHospital,
            long unclassified
    ) {
    }

    /**
     * One row of the disease ranking.
     *
     * @param changePercent month-over-month change against the previous month of the same report, in percent;
     *                      null for the oldest month or when the code had no case in the previous month
     */
    public record TopDiseaseMetric(
            String icd10Code,
            String diseaseNameVi,
            long caseCount,
            double percentage,
            Double changePercent
    ) {
    }
}
