package com.hpms.service.analytics.impl;

import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.exception.AppException;
import com.hpms.repository.report.IcdFrequencyReportRepository;
import com.hpms.repository.report.IcdFrequencyReportRepository.CountRow;
import com.hpms.repository.report.IcdFrequencyReportRepository.RankRow;
import com.hpms.repository.report.MonthlyMetricsRepository;
import com.hpms.repository.report.MonthlyMetricsRepository.BedRow;
import com.hpms.repository.report.MonthlyMetricsRepository.InpatientRow;
import com.hpms.repository.report.MonthlyMetricsRepository.MedicationRow;
import com.hpms.repository.report.MonthlyMetricsRepository.VisitRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MonthlyMetricsServiceImplTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-05T03:00:00Z"), ZoneOffset.UTC);

    private final MonthlyMetricsRepository repository = mock(MonthlyMetricsRepository.class);
    private final IcdFrequencyReportRepository icdRepository = mock(IcdFrequencyReportRepository.class);
    private final MonthlyMetricsServiceImpl service = new MonthlyMetricsServiceImpl(repository, icdRepository, CLOCK);

    @Test
    @DisplayName("No requested month means T-1, T-2 and T-3, newest first, and the numbers are aggregated")
    void defaultsToTheLastThreeCompletedMonths() {
        stubRows(12, 3, 9, 4, 2, 4.25, 1, 7, 2);
        stubDiagnoses(10, 8);

        MonthlyMetricsReportResponse report = service.generate(null);

        assertThat(report.evaluationMonth()).isEqualTo("2026-11");
        assertThat(report.comparisonPeriod()).isEqualTo("2026-09..2026-11");
        assertThat(report.months()).extracting(MonthlyMetricsResponse::reportMonth)
                .containsExactly("2026-11", "2026-10", "2026-09");
        MonthlyMetricsResponse newest = report.months().get(0);
        assertThat(newest.totalOutpatientVisits()).isEqualTo(12);
        assertThat(newest.emergencyVisits()).isEqualTo(3);
        assertThat(newest.dispositions())
                .isEqualTo(new MonthlyMetricsResponse.DispositionBreakdown(8, 3, 1, 0));
        assertThat(newest.bedOccupancyRate()).isEqualTo(51.67);
        assertThat(newest.averageLengthOfStayDays()).isEqualTo(4.25);
        assertThat(newest.totalLockedPrescriptions()).isEqualTo(7);
        assertThat(newest.safetyOverrideCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("The top diagnosis carries its share and the change against the previous month")
    void computesShareAndChange() {
        stubRows(12, 3, 9, 4, 2, 4.25, 1, 7, 2);
        stubDiagnoses(10, 8);

        MonthlyMetricsResponse newest = service.generateForEvaluationMonth(YearMonth.of(2026, 11)).months().get(0);

        assertThat(newest.topDiseases()).hasSize(1);
        assertThat(newest.topDiseases().get(0).caseCount()).isEqualTo(10);
        assertThat(newest.topDiseases().get(0).percentage()).isEqualTo(50.0);
        assertThat(newest.topDiseases().get(0).changePercent()).isEqualTo(25.0);
    }

    @Test
    @DisplayName("A future, malformed, duplicate or over-long month list is refused before any query")
    void rejectsInvalidMonths() {
        assertThatThrownBy(() -> service.generate(List.of("2027-01")))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_014"));
        assertThatThrownBy(() -> service.generate(List.of("2026-13")))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_014"));
        assertThatThrownBy(() -> service.generate(List.of("2026-11", "2026-11")))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_014"));
        List<String> thirteenMonths = java.util.stream.IntStream.range(0, 13)
                .mapToObj(back -> YearMonth.of(2026, 11).minusMonths(back).toString())
                .toList();
        assertThatThrownBy(() -> service.generate(thirteenMonths))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_014"));
        verifyNoInteractions(repository, icdRepository);
    }

    @Test
    @DisplayName("The administrator can widen the window to 12 months and rank up to 15 diagnoses")
    void acceptsAdminOptions() {
        stubRows(12, 3, 9, 4, 2, 4.25, 1, 7, 2);
        stubDiagnoses(10, 8);

        MonthlyMetricsReportResponse report =
                service.generateForEvaluationMonth(YearMonth.of(2026, 11), 12, 15);

        assertThat(report.months()).hasSize(12);
        assertThat(report.comparisonPeriod()).isEqualTo("2025-12..2026-11");
    }

    @Test
    @DisplayName("A window over 12 months or a ranking over 15 diagnoses is refused before any query")
    void rejectsOptionsOutOfRange() {
        assertThatThrownBy(() -> service.generateForEvaluationMonth(YearMonth.of(2026, 11), 13, 5))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_017"));
        assertThatThrownBy(() -> service.generateForEvaluationMonth(YearMonth.of(2026, 11), 3, 16))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_017"));
        assertThatThrownBy(() -> service.generate(List.of("2026-11"), 0))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_017"));
        verifyNoInteractions(repository, icdRepository);
    }

    /** Every month reports these counts; the diagnosis ranking depends on the month (see {@link #stubDiagnoses}). */
    private void stubRows(long total, long emergency, long nonEmergency, long admissions, long discharges,
                          Double alos, long maintenance, long locked, long overrides) {
        VisitRow visits = mock(VisitRow.class);
        when(visits.getTotal()).thenReturn(total);
        when(visits.getEmergency()).thenReturn(emergency);
        when(visits.getNonEmergency()).thenReturn(nonEmergency);
        when(visits.getDischargedHome()).thenReturn(8L);
        when(visits.getAdmitted()).thenReturn(3L);
        when(visits.getTransferred()).thenReturn(1L);
        when(visits.getUnclassified()).thenReturn(0L);
        when(repository.visits(any(), any())).thenReturn(visits);

        InpatientRow inpatients = mock(InpatientRow.class);
        when(inpatients.getAdmissions()).thenReturn(admissions);
        when(inpatients.getDischarges()).thenReturn(discharges);
        when(inpatients.getAverageStayDays()).thenReturn(alos);
        when(repository.inpatients(any(), any())).thenReturn(inpatients);

        BedRow beds = mock(BedRow.class);
        when(beds.getTotalBeds()).thenReturn(10L);
        when(beds.getOccupiedBedDays()).thenReturn(155.0);
        when(beds.getMaintenanceEvents()).thenReturn(maintenance);
        when(repository.beds(any(), any(), any())).thenReturn(beds);

        MedicationRow medications = mock(MedicationRow.class);
        when(medications.getLockedPrescriptions()).thenReturn(locked);
        when(medications.getSafetyOverrides()).thenReturn(overrides);
        when(repository.medications(any(), any())).thenReturn(medications);
    }

    /** The newest month has {@code newestCases} cases of J00, the older months {@code olderCases}. */
    private void stubDiagnoses(long newestCases, long olderCases) {
        RankRow newest = mock(RankRow.class);
        when(newest.getCode()).thenReturn("J00");
        when(newest.getName()).thenReturn("Viêm mũi họng cấp");
        when(newest.getTotal()).thenReturn(newestCases);
        RankRow older = mock(RankRow.class);
        when(older.getCode()).thenReturn("J00");
        when(older.getName()).thenReturn("Viêm mũi họng cấp");
        when(older.getTotal()).thenReturn(olderCases);
        CountRow counts = mock(CountRow.class);
        when(counts.getValid()).thenReturn(20L);
        when(icdRepository.counts(any(), any(), any(), isNull(), isNull(), isNull())).thenReturn(counts);
        when(icdRepository.ranking(any(), any(), any(), isNull(), isNull(), isNull(), eq(50)))
                .thenAnswer(invocation -> YearMonth.from(
                        ((Instant) invocation.getArgument(0)).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")))
                        .equals(YearMonth.of(2026, 11)) ? List.of(newest) : List.of(older));
    }
}
