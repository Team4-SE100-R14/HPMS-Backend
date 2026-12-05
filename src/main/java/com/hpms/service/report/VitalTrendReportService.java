package com.hpms.service.report;

import com.hpms.dto.response.report.VitalTrendReportResponse;
import com.hpms.enums.VitalParameter;
import com.hpms.enums.VitalResolution;

import java.util.List;

/** UC-REPORT-03: vital sign trajectory of one patient, for a doctor who has treated that patient. */
public interface VitalTrendReportService {

    /**
     * @param parameters the signs to analyse; empty means all six
     * @throws com.hpms.exception.AppException {@code RPT_005} bad code, {@code RPT_006} no health record,
     *         {@code RPT_008} the doctor never treated the patient, {@code RPT_007} no measurement at all
     */
    VitalTrendReportResponse generate(String patientId, List<VitalParameter> parameters, VitalResolution resolution,
                                      String actorUserId);
}
