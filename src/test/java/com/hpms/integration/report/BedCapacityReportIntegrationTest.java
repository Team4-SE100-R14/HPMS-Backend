package com.hpms.integration.report;

import com.hpms.dto.response.report.BedCapacityReportResponse;
import com.hpms.dto.response.report.BedUsageItem;
import com.hpms.exception.AppException;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.report.BedCapacityReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** UC-REPORT-01B against a real PostgreSQL. */
class BedCapacityReportIntegrationTest extends AbstractIntegrationTest {

    private static final String WARD = "DEP_INPATIENT";

    @Autowired private BedCapacityReportService service;
    @Autowired private JdbcTemplate jdbc;

    private ReportIntegrationFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
        fixture.department(WARD, "INPATIENT");
        fixture.department("DEP_OUTPATIENT", "OUTPATIENT");
    }

    @Test
    @DisplayName("Occupancy is occupied / (total - maintenance)")
    void occupancyAndStay() {
        String patient = fixture.patient("MALE", "1970-01-01");
        String other = fixture.patient("FEMALE", "1975-01-01");
        String bed1 = fixture.bed(WARD, "OCCUPIED");
        fixture.bed(WARD, "OCCUPIED");
        fixture.bed(WARD, "AVAILABLE");
        fixture.bed(WARD, "AVAILABLE");
        fixture.bed(WARD, "MAINTENANCE");
        fixture.bed("DEP_OUTPATIENT", "OCCUPIED"); // not an inpatient department: outside every scope
        fixture.admission(patient, WARD, "2026-01-01T00:00:00Z", "2026-01-05T00:00:00Z"); // 4 days
        fixture.admission(other, WARD, Instant.now().minus(2, ChronoUnit.DAYS).toString(), null); // about 2 days
        fixture.admission(fixture.patient("MALE", "1960-01-01"), WARD, "2026-01-01T00:00:00Z", null);
        jdbc.update("UPDATE inpatient_record SET status = 'INITIALIZED' WHERE discharge_date_time IS NULL "
                + "AND admission_date_time = CAST('2026-01-01T00:00:00Z' AS timestamptz)"); // not admitted yet: ignored

        BedCapacityReportResponse report = service.generate("ALL");

        assertThat(report.empty()).isFalse();
        assertThat(report.totalBeds()).isEqualTo(5);
        assertThat(report.statusCounts().occupied()).isEqualTo(2);
        assertThat(report.statusCounts().available()).isEqualTo(2);
        assertThat(report.statusCounts().pendingDisinfection()).isZero();
        assertThat(report.statusCounts().maintenance()).isEqualTo(1);
        assertThat(report.occupancyRate()).isEqualTo(50.0);
        assertThat(report.stayRecords()).isEqualTo(2);
        assertThat(report.averageStayDays()).isCloseTo(3.0, within(0.01));
        assertThat(report.departments()).singleElement().satisfies(d -> {
            assertThat(d.departmentCode()).isEqualTo(WARD);
            assertThat(d.occupancyRate()).isEqualTo(50.0);
        });
        assertThat(service.generate(WARD).totalBeds()).isEqualTo(5);
        assertThat(service.generate(null).totalBeds()).isEqualTo(5);
        assertThat(bed1).isNotNull();
    }

    @Test
    @DisplayName("When every bed is under maintenance the rate is unavailable, not zero; no stay gives no average")
    void metricsUnavailable() {
        fixture.bed(WARD, "MAINTENANCE");

        BedCapacityReportResponse report = service.generate(WARD);

        assertThat(report.empty()).isFalse();
        assertThat(report.occupancyRate()).isNull();
        assertThat(report.averageStayDays()).isNull();
        assertThat(report.stayRecords()).isZero();
    }

    @Test
    @DisplayName("A department without beds gives an empty report")
    void noBeds() {
        BedCapacityReportResponse report = service.generate(WARD);

        assertThat(report.empty()).isTrue();
        assertThat(report.occupancyRate()).isNull();
        assertThat(report.departments()).isEmpty();
    }

    @Test
    @DisplayName("An unknown department, or one that is not inpatient, is refused with RPT_003")
    void invalidDepartment() {
        for (String code : new String[] {"DEP_NOPE", "DEP_OUTPATIENT"}) {
            assertThatThrownBy(() -> service.generate(code))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_003"));
            assertThatThrownBy(() -> service.usageHistory(code, PageRequest.of(0, 10)))
                    .isInstanceOf(AppException.class);
        }
    }

    @Test
    @DisplayName("The usage history lists stays newest first with the patient code, paged")
    void history() {
        String patient = fixture.patient("MALE", "1970-01-01");
        String bed = fixture.bed(WARD, "OCCUPIED");
        String inpatient = fixture.admission(patient, WARD, "2026-01-01T00:00:00Z", null);
        fixture.bedUsage(inpatient, bed, "2026-01-01T00:00:00Z", "2026-01-03T00:00:00Z", "BED_TRANSFER");
        fixture.bedUsage(inpatient, bed, "2026-01-03T00:00:00Z", null, null);

        var page = service.usageHistory("ALL", PageRequest.of(0, 1));

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).singleElement().satisfies((BedUsageItem item) -> {
            assertThat(item.endTime()).isNull();
            assertThat(item.patientId()).isEqualTo(patient);
            assertThat(item.departmentCode()).isEqualTo(WARD);
        });
        assertThat(service.usageHistory(WARD, PageRequest.of(1, 1)).getContent())
                .singleElement().extracting(BedUsageItem::releaseReason).isEqualTo("BED_TRANSFER");
    }
}
