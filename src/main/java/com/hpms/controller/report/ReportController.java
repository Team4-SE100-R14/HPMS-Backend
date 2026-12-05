package com.hpms.controller.report;

import com.hpms.constant.ReportConstants;
import com.hpms.controller.common.PageParams;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.report.BedCapacityReportResponse;
import com.hpms.dto.response.report.BedUsageItem;
import com.hpms.dto.response.report.PatientVolumeReportResponse;
import com.hpms.enums.ReportAggregation;
import com.hpms.service.report.BedCapacityReportService;
import com.hpms.service.report.PatientVolumeReportService;
import org.springframework.data.domain.Page;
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
 * Hospital-wide reports (UC-REPORT-01A, 01B), for administrators only. Read-only; none of the responses is cacheable.
 */
@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize(ReportConstants.ADMIN_ONLY)
public class ReportController {

    private final PatientVolumeReportService patientVolumeService;
    private final BedCapacityReportService bedCapacityService;

    public ReportController(PatientVolumeReportService patientVolumeService,
                            BedCapacityReportService bedCapacityService) {
        this.patientVolumeService = patientVolumeService;
        this.bedCapacityService = bedCapacityService;
    }

    @GetMapping("/patient-volume")
    public ResponseEntity<BaseResponse<PatientVolumeReportResponse>> patientVolume(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam ReportAggregation mode) {
        PatientVolumeReportResponse report = patientVolumeService.generate(from, to, mode);
        return noStore(BaseResponse.ok(report.empty() ? ReportConstants.MSG_NO_INTAKE : "Success", report));
    }

    @GetMapping("/bed-capacity")
    public ResponseEntity<BaseResponse<BedCapacityReportResponse>> bedCapacity(
            @RequestParam(defaultValue = ReportConstants.ALL_DEPARTMENTS) String department) {
        BedCapacityReportResponse report = bedCapacityService.generate(department);
        return noStore(BaseResponse.ok(report.empty() ? ReportConstants.MSG_NO_BEDS : "Success", report));
    }

    @GetMapping("/bed-capacity/history")
    public ResponseEntity<BaseResponse<List<BedUsageItem>>> bedUsageHistory(
            @RequestParam(defaultValue = ReportConstants.ALL_DEPARTMENTS) String department,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + ReportConstants.HISTORY_DEFAULT_SIZE) int size) {
        Page<BedUsageItem> history = bedCapacityService.usageHistory(department,
                PageParams.validatedPageable(page, size, ReportConstants.HISTORY_MAX_SIZE));
        return noStore(BaseResponse.okPaged(history.getContent(),
                PaginationMeta.of(page, size, history.getTotalElements())));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }
}
