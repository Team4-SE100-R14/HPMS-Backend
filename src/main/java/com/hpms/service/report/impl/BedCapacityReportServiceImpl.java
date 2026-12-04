package com.hpms.service.report.impl;

import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.report.BedCapacityReportResponse;
import com.hpms.dto.response.report.BedCapacityReportResponse.BedStatusCounts;
import com.hpms.dto.response.report.BedCapacityReportResponse.DepartmentCapacity;
import com.hpms.dto.response.report.BedUsageItem;
import com.hpms.entity.auth.Department;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.report.BedCapacityReportRepository;
import com.hpms.repository.report.BedCapacityReportRepository.BedCountRow;
import com.hpms.repository.report.BedCapacityReportRepository.StayRow;
import com.hpms.service.report.BedCapacityReportService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class BedCapacityReportServiceImpl implements BedCapacityReportService {

    private final BedCapacityReportRepository repository;
    private final DepartmentRepository departmentRepository;
    private final Clock clock;

    public BedCapacityReportServiceImpl(BedCapacityReportRepository repository,
                                        DepartmentRepository departmentRepository, Clock clock) {
        this.repository = repository;
        this.departmentRepository = departmentRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public BedCapacityReportResponse generate(String department) {
        String scope = scopeOf(department);
        Instant now = clock.instant();
        String filter = ReportConstants.ALL_DEPARTMENTS.equals(scope) ? null : scope;
        List<BedCountRow> rows = repository.bedCounts(filter);
        if (rows.isEmpty()) {
            return new BedCapacityReportResponse(scope, now, true, 0, null, null, null, 0, List.of());
        }
        Map<String, Counter> byDepartment = new LinkedHashMap<>();
        Counter overall = new Counter(null, null);
        for (BedCountRow row : rows) {
            byDepartment.computeIfAbsent(row.getDepartmentCode(),
                    code -> new Counter(code, row.getDepartmentName())).add(row.getStatus(), row.getTotal());
            overall.add(row.getStatus(), row.getTotal());
        }
        StayRow stay = repository.averageStay(filter, now);
        return new BedCapacityReportResponse(scope, now, false, overall.total(), overall.counts(), overall.occupancy(),
                stay.getDays() == null ? null : round(stay.getDays()), stay.getRecords(),
                byDepartment.values().stream().map(Counter::toDepartment).toList());
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Page<BedUsageItem> usageHistory(String department, Pageable pageable) {
        String scope = scopeOf(department);
        return repository.usageHistory(ReportConstants.ALL_DEPARTMENTS.equals(scope) ? null : scope, pageable)
                .map(r -> new BedUsageItem(r.getHistoryId(), r.getBedId(), r.getRoomNumber(), r.getDepartmentCode(),
                        r.getInpatientId(), r.getPatientId(), r.getStartTime(), r.getEndTime(), r.getReleaseReason()));
    }

    /** {@code ALL} for a blank value; otherwise the code of an existing inpatient department. */
    private String scopeOf(String department) {
        if (department == null || department.isBlank() || ReportConstants.ALL_DEPARTMENTS.equals(department.strip())) {
            return ReportConstants.ALL_DEPARTMENTS;
        }
        Department found = departmentRepository.findById(department.strip())
                .filter(d -> ReportConstants.INPATIENT_DEPARTMENT_TYPE.equals(d.getDepartmentType()))
                .orElseThrow(() -> new AppException(ReportErrorCode.DEPARTMENT_INVALID));
        return found.getDepartmentCode();
    }

    private static double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Beds of one scope by status, and the occupancy they give: OCCUPIED / (total - MAINTENANCE). */
    private static final class Counter {
        private final String code;
        private final String name;
        private long available;
        private long occupied;
        private long pendingDisinfection;
        private long maintenance;

        Counter(String code, String name) {
            this.code = code;
            this.name = name;
        }

        void add(String status, long count) {
            switch (status) {
                case "AVAILABLE" -> available += count;
                case "OCCUPIED" -> occupied += count;
                case "PENDING_DISINFECTION" -> pendingDisinfection += count;
                case "MAINTENANCE" -> maintenance += count;
                default -> throw new IllegalStateException("Unknown bed status " + status);
            }
        }

        int total() {
            return (int) (available + occupied + pendingDisinfection + maintenance);
        }

        BedStatusCounts counts() {
            return new BedStatusCounts(available, occupied, pendingDisinfection, maintenance);
        }

        /** Percent; null when every bed is under maintenance (nothing to divide by). */
        Double occupancy() {
            long usable = total() - maintenance;
            return usable <= 0 ? null : round(occupied * 100.0 / usable);
        }

        DepartmentCapacity toDepartment() {
            return new DepartmentCapacity(code, name, total(), counts(), occupancy());
        }
    }
}
