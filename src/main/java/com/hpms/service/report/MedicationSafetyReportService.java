package com.hpms.service.report;

import com.hpms.dto.response.report.MedicationSafetyReportResponse;
import com.hpms.enums.DdiSeverity;
import com.hpms.service.encounter.Caller;

import java.time.LocalDate;
import java.util.List;

/** UC-REPORT-04: medication safety audit of locked prescriptions. */
public interface MedicationSafetyReportService {

    /**
     * @param severities warning levels to report on; empty means all
     * @param doctorId   staff code of the prescriber to look at; ignored for a doctor, who only sees their own
     *                   prescriptions
     * @param medication part of an active ingredient or trade name, or a medication code; blank for all
     */
    MedicationSafetyReportResponse generate(Caller caller, LocalDate from, LocalDate to, List<DdiSeverity> severities,
                                            String doctorId, String medication);
}
