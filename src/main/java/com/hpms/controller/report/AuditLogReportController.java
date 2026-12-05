package com.hpms.controller.report;

import com.hpms.constant.ReportConstants;
import com.hpms.controller.common.PageParams;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.report.AuditLogDetail;
import com.hpms.dto.response.report.AuditLogItem;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.AuditLogReportService;
import com.hpms.service.report.AuditLogReportService.Filter;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Audit trail search (UC-REPORT-05) for administrators (the whole hospital), doctors and nurses (their departments).
 * Read-only, and the entries it returns may carry sensitive context, so nothing is cacheable.
 */
@RestController
@RequestMapping("/api/v1/reports/audit-logs")
@PreAuthorize(ReportConstants.ADMIN_DOCTOR_NURSE)
public class AuditLogReportController {

    private final AuditLogReportService service;

    public AuditLogReportController(AuditLogReportService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<List<AuditLogItem>>> search(
            Caller caller,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String actionType,
            @RequestParam(required = false) String dataEntity,
            @RequestParam(required = false) String targetId,
            @RequestParam(required = false) String outcome,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + ReportConstants.AUDIT_DEFAULT_SIZE) int size) {
        Page<AuditLogItem> logs = service.search(caller,
                new Filter(from, to, actor, actionType, dataEntity, targetId, outcome),
                PageParams.validatedPageable(page, size, ReportConstants.AUDIT_MAX_SIZE));
        return noStore(BaseResponse.okPaged(logs.isEmpty() ? ReportConstants.MSG_NO_AUDIT_LOGS : "Success",
                logs.getContent(), PaginationMeta.of(page, size, logs.getTotalElements())));
    }

    @GetMapping("/{logId}")
    public ResponseEntity<BaseResponse<AuditLogDetail>> detail(Caller caller, @PathVariable String logId) {
        return noStore(BaseResponse.ok(service.detail(caller, logId)));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }
}
