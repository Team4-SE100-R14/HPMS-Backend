package com.hpms.service.report.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.report.AuditLogDetail;
import com.hpms.dto.response.report.AuditLogItem;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.report.AuditLogReportRepository;
import com.hpms.repository.report.AuditLogReportRepository.Row;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.AuditLogReportService;
import com.hpms.service.report.ReportPeriod;
import com.hpms.util.AuditDetailSanitizer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Set;

@Service
public class AuditLogReportServiceImpl implements AuditLogReportService {

    /** The values the database accepts in {@code action_type} and {@code outcome}. */
    private static final Set<String> ACTIONS = Set.of(AuditConstants.ACTION_LOGIN, AuditConstants.ACTION_LOGOUT,
            AuditConstants.ACTION_VIEW, AuditConstants.ACTION_ADD, AuditConstants.ACTION_UPDATE,
            AuditConstants.ACTION_CANCEL, AuditConstants.ACTION_LOCK, AuditConstants.ACTION_AUTO_LOCK,
            AuditConstants.ACTION_DELETE, AuditConstants.ACTION_EXPORT, AuditConstants.ACTION_UNMASK, AuditConstants.ACTION_RESET_MFA,
            AuditConstants.ACTION_SYSTEM_WARNING);
    private static final Set<String> OUTCOMES = Set.of(AuditConstants.OUTCOME_SUCCESS, AuditConstants.OUTCOME_FAILURE);
    /** Stands in for the department list of an unscoped search, which ignores it. */
    private static final List<String> NO_DEPARTMENTS = List.of("-");

    private final AuditLogReportRepository repository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AuditLogReportServiceImpl(AuditLogReportRepository repository, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Page<AuditLogItem> search(Caller caller, Filter filter, Pageable pageable) {
        ReportPeriod period = ReportPeriod.of(filter.from(), filter.to(),
                clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate());
        String actor = blankToNull(filter.actor());
        String entity = blankToNull(filter.dataEntity());
        String target = blankToNull(filter.targetId());
        String action = blankToNull(filter.actionType());
        String outcome = blankToNull(filter.outcome());
        if (action != null && !ACTIONS.contains(action) || outcome != null && !OUTCOMES.contains(outcome)
                || entity != null && entity.length() > ReportConstants.AUDIT_ENTITY_MAX
                || target != null && target.length() > ReportConstants.AUDIT_TARGET_MAX
                || actor != null && actor.length() > ReportConstants.AUDIT_TARGET_MAX) {
            throw new AppException(ReportErrorCode.INVALID_FILTER);
        }
        boolean scoped = !Role.ADMIN.is(caller.role());
        Collection<String> departments = departmentsOf(caller, scoped);
        // an actor outside the caller's departments is refused, not answered with an empty list that hides the reason
        if (scoped && actor != null && repository.search(period.start(), period.end(), actor, null, null, null, null,
                false, NO_DEPARTMENTS, Pageable.ofSize(1)).hasContent()
                && !repository.search(period.start(), period.end(), actor, null, null, null, null, true, departments,
                Pageable.ofSize(1)).hasContent()) {
            throw new AppException(ReportErrorCode.AUDIT_SCOPE_FORBIDDEN);
        }
        return repository.search(period.start(), period.end(), actor, action, entity, target, outcome, scoped,
                departments, pageable).map(AuditLogReportServiceImpl::toItem);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public AuditLogDetail detail(Caller caller, String logId) {
        boolean scoped = !Role.ADMIN.is(caller.role());
        var row = repository.detail(logId, scoped, departmentsOf(caller, scoped))
                .orElseThrow(() -> new AppException(ReportErrorCode.AUDIT_LOG_NOT_FOUND));
        return new AuditLogDetail(toItem(row), AuditDetailSanitizer.sanitize(objectMapper, row.getChangeDiff()));
    }

    private static Collection<String> departmentsOf(Caller caller, boolean scoped) {
        if (!scoped) {
            return NO_DEPARTMENTS;
        }
        if (caller.departmentCodes() == null || caller.departmentCodes().isEmpty()) {
            throw new AppException(ReportErrorCode.AUDIT_SCOPE_FORBIDDEN);
        }
        return caller.departmentCodes();
    }

    private static AuditLogItem toItem(Row row) {
        return new AuditLogItem(row.getLogId(), row.getAt(), row.getActorUserId(), row.getActorUsername(),
                row.getActorStaffId(), row.getAction(), row.getEntity(), row.getTargetId(), row.getOutcome(),
                Boolean.TRUE.equals(row.getHasDetail()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
