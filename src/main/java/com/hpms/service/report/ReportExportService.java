package com.hpms.service.report;

import com.hpms.dto.request.report.ExportReportRequest;
import com.hpms.enums.ReportCode;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.export.ExportedReport;

/** UC-REPORT-06: export of a report as PDF or XLSX, sealed with the user, the time and a SHA-256 hash. */
public interface ReportExportService {

    /**
     * Runs the report again for the caller from the filters of the request, writes it to a temporary file and records
     * the export in {@code report_export_log} and in the audit trail. The file is complete or does not exist: a failure
     * leaves no file, records a {@code FAILED} export and answers {@code RPT_013}.
     *
     * <p>The SHA-256 is taken over the report as it was exported (code, user, time, filters and every cell), because a
     * file cannot contain a hash of itself. It is printed on the file and kept in the log.
     *
     * @throws com.hpms.exception.AppException {@code RPT_011} when the caller's role may not export this report, and
     *         whatever the report itself refuses (period, filters, scope); {@code RPT_013} when the file cannot be made
     */
    ExportedReport export(Caller caller, ReportCode report, ExportReportRequest request);
}
