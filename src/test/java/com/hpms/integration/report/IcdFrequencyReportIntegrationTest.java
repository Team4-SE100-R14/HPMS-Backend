package com.hpms.integration.report;

import com.hpms.dto.response.report.IcdFrequencyReportResponse;
import com.hpms.enums.AgeGroup;
import com.hpms.exception.AppException;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.report.IcdFrequencyReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** UC-REPORT-02 against a real PostgreSQL. */
class IcdFrequencyReportIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 3, 31);

    @Autowired private IcdFrequencyReportService service;
    @Autowired private JdbcTemplate jdbc;

    private ReportIntegrationFixture fixture;
    private String admin;
    private String doctor;

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
        fixture.department("DEP_INPATIENT", "INPATIENT");
        fixture.icd("J00", "Viêm mũi họng cấp");
        fixture.icd("I10", "Tăng huyết áp");
        admin = fixture.staff("ADMIN")[0];
        doctor = fixture.staff("DOCTOR")[1];
    }

    private void seed() {
        String woman = fixture.patient("FEMALE", "1996-05-01"); // 29 or 30: AGE_18_39
        String man = fixture.patient("MALE", "1950-01-01");     // 75: AGE_60_PLUS
        fixture.diagnosedVisit(woman, "2026-01-10T03:00:00Z", "J00", doctor);
        fixture.diagnosedVisit(woman, "2026-01-20T03:00:00Z", "J00", doctor);
        fixture.diagnosedVisit(man, "2026-02-10T03:00:00Z", "I10", doctor);
        fixture.diagnosedVisit(man, "2026-02-11T03:00:00Z", null, doctor); // no code: unmapped
        String stay = fixture.admission(man, "DEP_INPATIENT", "2026-02-01T03:00:00Z", "2026-02-05T03:00:00Z");
        fixture.lockDischarge(stay, "J00");
        // never counted: signed outside the period, and an open visit
        fixture.diagnosedVisit(woman, "2026-05-10T03:00:00Z", "J00", doctor);
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, exam_date_time, "
                + "chief_complaint, status, final_icd10_code) VALUES ('enc_open', ?, ?, CAST('2026-02-12T03:00:00Z' "
                + "AS timestamptz), 'cough', 'IN_PROGRESS', 'I10')", man, "rec_" + man);
    }

    @Test
    @DisplayName("Cases of outpatient and inpatient records are ranked by code with their share of the valid cases")
    void ranking() {
        seed();

        IcdFrequencyReportResponse report = service.generate(FROM, TO, null, null, 10, admin);

        assertThat(report.empty()).isFalse();
        assertThat(report.validCases()).isEqualTo(4);
        assertThat(report.unmappedCases()).isEqualTo(1);
        assertThat(report.items()).extracting("rank", "icd10Code", "caseCount", "percentage")
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "J00", 3L, 75.0),
                        org.assertj.core.groups.Tuple.tuple(2, "I10", 1L, 25.0));
        assertThat(report.items().get(0).diseaseNameVi()).isEqualTo("Viêm mũi họng cấp");
    }

    @Test
    @DisplayName("The ranking is cut to the top size, and the share still uses every valid case")
    void topCut() {
        seed();
        fixture.icd("A00", "Bệnh tả");
        fixture.diagnosedVisit(fixture.patient("MALE", "1980-01-01"), "2026-03-01T03:00:00Z", "A00", doctor);

        IcdFrequencyReportResponse report = service.generate(FROM, TO, null, null, 10, admin);
        assertThat(report.items()).hasSize(3);
        assertThat(report.validCases()).isEqualTo(5);
    }

    @Test
    @DisplayName("Gender and age band filter the cases; the age is taken on the day of the case")
    void filters() {
        seed();

        IcdFrequencyReportResponse women = service.generate(FROM, TO, "FEMALE", null, 10, admin);
        assertThat(women.validCases()).isEqualTo(2);
        assertThat(women.items()).extracting("icd10Code").containsExactly("J00");

        IcdFrequencyReportResponse old = service.generate(FROM, TO, null, AgeGroup.AGE_60_PLUS, 10, admin);
        assertThat(old.validCases()).isEqualTo(2);
        assertThat(service.generate(FROM, TO, null, AgeGroup.UNDER_18, 10, admin).empty()).isTrue();
    }

    @Test
    @DisplayName("Unmapped diagnoses are left out of the ranking and recorded in the audit trail as a system warning")
    void unmappedIsAudited() {
        seed();

        service.generate(FROM, TO, null, null, 10, admin);

        assertThat(jdbc.queryForList("SELECT change_diff::text FROM system_audit_log WHERE action_type = "
                + "'SYSTEM_WARNING' AND actor_id = ?", String.class, admin))
                .singleElement().asString().contains("Incomplete diagnostic coding detected").contains("\"1\"");
    }

    @Test
    @DisplayName("No valid case gives an empty report and writes no warning")
    void empty() {
        IcdFrequencyReportResponse report = service.generate(FROM, TO, null, null, 50, admin);

        assertThat(report.empty()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM system_audit_log", Integer.class)).isZero();
    }

    @Test
    @DisplayName("A bad period, size or gender is refused")
    void invalid() {
        assertThatThrownBy(() -> service.generate(TO, FROM, null, null, 10, admin))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_001"));
        assertThatThrownBy(() -> service.generate(FROM, TO, null, null, 5, admin))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_004"));
        assertThatThrownBy(() -> service.generate(FROM, TO, "X", null, 10, admin))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_004"));
    }
}
