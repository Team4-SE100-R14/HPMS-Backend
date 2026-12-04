package com.hpms.integration.report;

import com.hpms.dto.response.report.PatientVolumeReportResponse;
import com.hpms.dto.response.report.PatientVolumeReportResponse.LabelCount;
import com.hpms.enums.ReportAggregation;
import com.hpms.exception.AppException;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.report.PatientVolumeReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** UC-REPORT-01A against a real PostgreSQL. */
class PatientVolumeReportIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 3, 31);

    @Autowired private PatientVolumeReportService service;
    @Autowired private JdbcTemplate jdbc;

    private ReportIntegrationFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
        fixture.department("DEP_INPATIENT", "INPATIENT");
    }

    @Test
    @DisplayName("A patient with several visits and admissions counts once; age, gender, outcome and period are right")
    void aggregates() {
        String adult = fixture.patient("FEMALE", "1990-05-01");
        fixture.completedVisit(adult, "2026-01-10T03:00:00Z", "OUTPATIENT_COMPLETED");
        fixture.completedVisit(adult, "2026-01-20T03:00:00Z", "INPATIENT_ADMISSION");
        String child = fixture.patient("MALE", "2016-02-01");
        fixture.completedVisit(child, "2026-02-10T03:00:00Z", null);
        fixture.admission(child, "DEP_INPATIENT", "2026-02-11T03:00:00Z", null);
        String outside = fixture.patient("OTHER", "1950-01-01");
        fixture.completedVisit(outside, "2026-04-10T03:00:00Z", "TRANSFER_OUT");

        PatientVolumeReportResponse month = service.generate(FROM, TO, ReportAggregation.MONTH);

        assertThat(month.empty()).isFalse();
        assertThat(month.uniquePatients()).isEqualTo(2);
        assertThat(month.outpatientVisits()).isEqualTo(3);
        assertThat(month.inpatientAdmissions()).isEqualTo(1);
        assertThat(counts(month.genders())).containsEntry("FEMALE", 1L).containsEntry("MALE", 1L)
                .containsEntry("OTHER", 0L);
        assertThat(counts(month.ageGroups())).containsEntry("AGE_18_39", 1L).containsEntry("UNDER_18", 1L)
                .containsEntry("AGE_60_PLUS", 0L);
        assertThat(counts(month.outcomes())).containsEntry("OUTPATIENT_COMPLETED", 1L)
                .containsEntry("INPATIENT_ADMISSION", 1L).containsEntry("TRANSFER_OUT", 0L)
                .containsEntry("UNCLASSIFIED", 1L);
        assertThat(month.periods()).extracting("period", "uniquePatients", "intakes")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("2026-01", 1L, 2L),
                        org.assertj.core.groups.Tuple.tuple("2026-02", 1L, 2L));

        PatientVolumeReportResponse year = service.generate(FROM, TO, ReportAggregation.YEAR);
        assertThat(year.periods()).extracting("period", "uniquePatients", "intakes")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("2026", 2L, 4L));
    }

    @Test
    @DisplayName("A visit on the last day, late in the evening local time, belongs to that day")
    void lastDayIsInclusive() {
        String patient = fixture.patient("MALE", "1980-01-01");
        // 23:30 on 31 March in Ho Chi Minh City is 16:30 UTC the same day
        fixture.completedVisit(patient, "2026-03-31T16:30:00Z", "OUTPATIENT_COMPLETED");
        // 00:30 on 1 April local time is 17:30 UTC on 31 March: already outside
        fixture.completedVisit(fixture.patient("MALE", "1980-01-01"), "2026-03-31T17:30:00Z", "OUTPATIENT_COMPLETED");

        assertThat(service.generate(FROM, TO, ReportAggregation.MONTH).uniquePatients()).isEqualTo(1);
    }

    @Test
    @DisplayName("A period with no intake gives an empty report, not zero-filled charts")
    void empty() {
        PatientVolumeReportResponse report = service.generate(FROM, TO, ReportAggregation.MONTH);

        assertThat(report.empty()).isTrue();
        assertThat(report.periods()).isEmpty();
        assertThat(report.ageGroups()).isEmpty();
    }

    @Test
    @DisplayName("An invalid period is refused before any query")
    void invalidPeriod() {
        assertThatThrownBy(() -> service.generate(TO, FROM, ReportAggregation.MONTH))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_001"));
        assertThatThrownBy(() -> service.generate(FROM, LocalDate.now().plusDays(2), ReportAggregation.MONTH))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_002"));
    }

    private static java.util.Map<String, Long> counts(List<LabelCount> items) {
        return items.stream().collect(java.util.stream.Collectors.toMap(LabelCount::label, LabelCount::count));
    }
}
