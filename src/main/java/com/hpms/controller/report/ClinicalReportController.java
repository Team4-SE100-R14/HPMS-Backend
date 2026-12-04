package com.hpms.controller.report;

import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.report.IcdFrequencyReportResponse;
import com.hpms.dto.response.report.VitalTrendReportResponse;
import com.hpms.enums.AgeGroup;
import com.hpms.enums.VitalParameter;
import com.hpms.enums.VitalResolution;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.IcdFrequencyReportService;
import com.hpms.service.report.VitalTrendReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Reports a doctor may run: disease frequency (UC-REPORT-02, administrators too) and the vital sign trajectory of a
 * patient (UC-REPORT-03, doctors only). Read-only; none of the responses is cacheable.
 */
@RestController
@RequestMapping("/api/v1/reports")
public class ClinicalReportController {

    private final IcdFrequencyReportService icdService;
    private final VitalTrendReportService vitalService;

    public ClinicalReportController(IcdFrequencyReportService icdService, VitalTrendReportService vitalService) {
        this.icdService = icdService;
        this.vitalService = vitalService;
    }

    @GetMapping("/icd-frequency")
    @PreAuthorize(ReportConstants.ADMIN_OR_DOCTOR)
    public ResponseEntity<BaseResponse<IcdFrequencyReportResponse>> icdFrequency(
            Caller caller,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String gender,
            @RequestParam(required = false) AgeGroup ageGroup,
            @RequestParam(defaultValue = "" + ReportConstants.TOP_SMALL) int top) {
        IcdFrequencyReportResponse report = icdService.generate(from, to, gender, ageGroup, top, caller.userId());
        return noStore(BaseResponse.ok(report.empty() ? ReportConstants.MSG_NO_DIAGNOSES : "Success", report));
    }

    @GetMapping("/vital-trends")
    @PreAuthorize(ReportConstants.DOCTOR_ONLY)
    public ResponseEntity<BaseResponse<VitalTrendReportResponse>> vitalTrends(
            Caller caller,
            @RequestParam String patientId,
            @RequestParam(required = false) List<VitalParameter> parameters,
            @RequestParam VitalResolution resolution) {
        return noStore(BaseResponse.ok(vitalService.generate(patientId, parameters, resolution, caller.userId())));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }
}
