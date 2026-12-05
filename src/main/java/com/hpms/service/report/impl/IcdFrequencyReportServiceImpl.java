package com.hpms.service.report.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.report.IcdFrequencyReportResponse;
import com.hpms.dto.response.report.IcdFrequencyReportResponse.Item;
import com.hpms.enums.AgeGroup;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.report.IcdFrequencyReportRepository;
import com.hpms.repository.report.IcdFrequencyReportRepository.CountRow;
import com.hpms.repository.report.IcdFrequencyReportRepository.RankRow;
import com.hpms.service.report.IcdFrequencyReportService;
import com.hpms.service.report.ReportPeriod;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
public class IcdFrequencyReportServiceImpl implements IcdFrequencyReportService {

    private static final String ZONE = AccountConstants.HOSPITAL_ZONE.getId();
    private static final Set<String> GENDERS = Set.of("MALE", "FEMALE", "OTHER");

    private final IcdFrequencyReportRepository repository;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate readOnly;

    public IcdFrequencyReportServiceImpl(IcdFrequencyReportRepository repository, AccountAuditRecorder audit,
                                         Clock clock, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.audit = audit;
        this.clock = clock;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.readOnly.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public IcdFrequencyReportResponse generate(LocalDate from, LocalDate to, String gender, AgeGroup ageGroup,
                                               int top, String actorUserId) {
        if (top != ReportConstants.TOP_SMALL && top != ReportConstants.TOP_LARGE
                || gender != null && !GENDERS.contains(gender)) {
            throw new AppException(ReportErrorCode.INVALID_FILTER);
        }
        Instant now = clock.instant();
        ReportPeriod period = ReportPeriod.of(from, to, now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate());
        Integer minAge = ageGroup == null ? null : ageGroup.minAge();
        Integer maxAge = ageGroup == null ? null : ageGroup.maxAge();

        // the query runs read-only; the audit entry of incomplete coding is written after it, in its own transaction
        Rows rows = readOnly.execute(status -> new Rows(
                repository.counts(period.start(), period.end(), ZONE, gender, minAge, maxAge),
                repository.ranking(period.start(), period.end(), ZONE, gender, minAge, maxAge, top)));
        long valid = rows.counts().getValid();
        long unmapped = rows.counts().getUnmapped();
        if (unmapped > 0) {
            audit.record(actorUserId, AuditConstants.ACTION_SYSTEM_WARNING, ReportConstants.ENTITY_ICD_REPORT, null,
                    AuditJson.object().put("warning", ReportConstants.MSG_INCOMPLETE_CODING)
                            .put("unmappedCases", String.valueOf(unmapped))
                            .put("from", from.toString()).put("to", to.toString()).build());
        }
        List<Item> items = new ArrayList<>();
        for (RankRow row : rows.ranking()) {
            items.add(new Item(items.size() + 1, row.getCode(), row.getName(), row.getTotal(),
                    BigDecimal.valueOf(row.getTotal() * 100.0 / valid).setScale(2, RoundingMode.HALF_UP).doubleValue()));
        }
        return new IcdFrequencyReportResponse(from, to, gender, ageGroup, top, now, valid == 0, valid, unmapped, items);
    }

    private record Rows(CountRow counts, List<RankRow> ranking) {
    }
}
