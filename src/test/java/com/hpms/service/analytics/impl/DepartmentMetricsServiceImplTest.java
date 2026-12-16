package com.hpms.service.analytics.impl;

import com.hpms.repository.report.MonthlyMetricsRepository;
import com.hpms.repository.report.MonthlyMetricsRepository.DepartmentBedRow;
import com.hpms.repository.report.MonthlyMetricsRepository.DepartmentInpatientRow;
import com.hpms.repository.report.MonthlyMetricsRepository.DepartmentVisitRow;
import com.hpms.service.analytics.DepartmentMetrics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DepartmentMetricsServiceImplTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T03:00:00Z"), ZoneOffset.UTC);

    private final MonthlyMetricsRepository repository = mock(MonthlyMetricsRepository.class);
    private final DepartmentMetricsServiceImpl service = new DepartmentMetricsServiceImpl(repository, CLOCK);

    @Test
    @DisplayName("Visits, admissions and beds are merged per department and occupancy is computed")
    void mergesPerDepartment() {
        DepartmentVisitRow khhVisits = visit("KHH", 10);
        DepartmentVisitRow icuVisits = visit("ICU", 5);
        DepartmentInpatientRow khhAdmissions = admission("KHH", 2);
        DepartmentInpatientRow icuAdmissions = admission("ICU", 1);
        DepartmentBedRow khhBeds = bed("KHH", 10, 300.0);

        when(repository.visitsByDepartment(any(), any())).thenReturn(List.of(khhVisits, icuVisits));
        when(repository.inpatientsByDepartment(any(), any())).thenReturn(List.of(khhAdmissions, icuAdmissions));
        when(repository.bedsByDepartment(any(), any(), any())).thenReturn(List.of(khhBeds));

        List<DepartmentMetrics> rows = service.generate(YearMonth.of(2026, 11));

        assertThat(rows).extracting(DepartmentMetrics::departmentCode).containsExactly("ICU", "KHH");
        DepartmentMetrics khh = rows.get(1);
        assertThat(khh.outpatientVisits()).isEqualTo(10);
        assertThat(khh.inpatientAdmissions()).isEqualTo(2);
        assertThat(khh.bedCapacity()).isEqualTo(10);
        assertThat(khh.occupiedBeds()).isEqualTo(10);
        assertThat(khh.occupancyRatePct()).isEqualTo(100.0);

        DepartmentMetrics icu = rows.get(0);
        assertThat(icu.bedCapacity()).isZero();
        assertThat(icu.occupancyRatePct()).isZero();
    }

    private static DepartmentVisitRow visit(String code, long total) {
        DepartmentVisitRow row = mock(DepartmentVisitRow.class);
        when(row.getDepartmentCode()).thenReturn(code);
        when(row.getOutpatientVisits()).thenReturn(total);
        return row;
    }

    private static DepartmentInpatientRow admission(String code, long total) {
        DepartmentInpatientRow row = mock(DepartmentInpatientRow.class);
        when(row.getDepartmentCode()).thenReturn(code);
        when(row.getInpatientAdmissions()).thenReturn(total);
        return row;
    }

    private static DepartmentBedRow bed(String code, long totalBeds, double occupiedBedDays) {
        DepartmentBedRow row = mock(DepartmentBedRow.class);
        when(row.getDepartmentCode()).thenReturn(code);
        when(row.getTotalBeds()).thenReturn(totalBeds);
        when(row.getOccupiedBedDays()).thenReturn(occupiedBedDays);
        return row;
    }
}
