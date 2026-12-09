package com.hpms.service.report;

import com.hpms.dto.response.report.AuditLogDetail;
import com.hpms.dto.response.report.AuditLogItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

/** UC-REPORT-05: search of the audit trail (administrators only). */
public interface AuditLogReportService {

    /** Optional filters are null. */
    record Filter(LocalDate from, LocalDate to, String actor, String actionType, String dataEntity, String targetId,
                  String outcome) {
    }

    /**
     * Searches the whole hospital; the caller's role is checked by the controller.
     *
     * @throws com.hpms.exception.AppException {@code RPT_001}/{@code RPT_002} period, {@code RPT_004} filter
     */
    Page<AuditLogItem> search(Filter filter, Pageable pageable);

    /** @throws com.hpms.exception.AppException {@code RPT_010} when the entry does not exist */
    AuditLogDetail detail(String logId);
}
