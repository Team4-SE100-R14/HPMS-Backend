package com.hpms.service.report;

import com.hpms.dto.response.report.AuditLogDetail;
import com.hpms.dto.response.report.AuditLogItem;
import com.hpms.service.encounter.Caller;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

/** UC-REPORT-05: search of the audit trail, within the scope of the caller. */
public interface AuditLogReportService {

    /** Optional filters are null. */
    record Filter(LocalDate from, LocalDate to, String actor, String actionType, String dataEntity, String targetId,
                  String outcome) {
    }

    /**
     * An administrator searches the whole hospital; a doctor or a nurse only the actions of staff who work in one of
     * their own departments.
     *
     * @throws com.hpms.exception.AppException {@code RPT_001}/{@code RPT_002} period, {@code RPT_004} filter,
     *         {@code RPT_009} no department, or an actor outside them
     */
    Page<AuditLogItem> search(Caller caller, Filter filter, Pageable pageable);

    /** @throws com.hpms.exception.AppException {@code RPT_010} when the entry does not exist or is out of scope */
    AuditLogDetail detail(Caller caller, String logId);
}
