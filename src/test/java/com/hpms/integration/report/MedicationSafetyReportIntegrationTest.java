package com.hpms.integration.report;

import com.hpms.dto.response.report.MedicationSafetyReportResponse;
import com.hpms.enums.DdiSeverity;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.MedicationSafetyReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** UC-REPORT-04 against a real PostgreSQL. */
class MedicationSafetyReportIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 3, 31);
    private static final String INTERACTION = "{\"warningType\":\"INTERACTION\",\"severity\":\"%s\",\"title\":\"t\","
            + "\"message\":\"m\",\"ingredientA\":\"%s\",\"ingredientB\":\"%s\"}";

    @Autowired private MedicationSafetyReportService service;
    @Autowired private JdbcTemplate jdbc;

    private ReportIntegrationFixture fixture;
    private String[] doctor1;
    private String[] doctor2;
    private final Caller admin = new Caller("usr_admin", "ADMIN", List.of());

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
        doctor1 = fixture.staff("DOCTOR");
        doctor2 = fixture.staff("DOCTOR");
        fixture.medication("med_w", "Coumadin", "Warfarin", "MED-X");
        fixture.medication("med_p", "Panadol", "Paracetamol", "MED-P");
        seed();
    }

    private String locked(String[] doctor, String code, String at, String parent) {
        String patient = fixture.patient("MALE", "1970-01-01");
        return fixture.prescription(fixture.openEncounter(patient, doctor[1]), doctor[1], code, "LOCKED", at, parent);
    }

    private static String cards(String... cards) {
        return "[" + String.join(",", cards) + "]";
    }

    private void seed() {
        String p1 = locked(doctor1, "DT-26-0001", "2026-01-10T03:00:00Z", null);
        fixture.safetyCheck(p1, doctor1[1], "2026-01-10T02:00:00Z", "BLOCK", null,
                cards(INTERACTION.formatted("SEVERE", "a", "b"))); // an old block, replaced by the check below
        fixture.safetyCheck(p1, doctor1[1], "2026-01-10T02:30:00Z", "ALLOW", null,
                cards("{\"warningType\":\"INTERACTION_UNVERIFIED\",\"severity\":\"INFO\"}"));
        fixture.line(p1, "med_p");

        String p2 = locked(doctor1, "DT-26-0002", "2026-01-11T03:00:00Z", null);
        fixture.safetyCheck(p2, doctor1[1], "2026-01-11T02:30:00Z", "WARNING", "Dùng lâu năm, theo dõi INR",
                cards(INTERACTION.formatted("MODERATE", "Warfarin", "Aspirin")));
        fixture.line(p2, "med_w");

        String p3 = locked(doctor2, "DT-26-0003", "2026-01-12T03:00:00Z", null);
        fixture.safetyCheck(p3, doctor2[1], "2026-01-12T02:30:00Z", "WARNING", "Không có lựa chọn khác",
                cards(INTERACTION.formatted("MODERATE", "aspirin", "warfarin"),
                        INTERACTION.formatted("MILD", "ibuprofen", "aspirin")));

        locked(doctor2, "DT-26-0004", "2026-01-13T03:00:00Z", null); // no safety check at all

        String p5 = locked(doctor1, "DT-26-0005", "2026-01-14T03:00:00Z", null);
        fixture.safetyCheck(p5, doctor1[1], "2026-01-14T02:30:00Z", "ALLOW", null,
                cards("{\"warningType\":\"ALLERGY\",\"severity\":\"ANAPHYLAXIS\",\"activeIngredient\":\"penicillin\"}"));

        String p6 = locked(doctor1, "DT-26-0006", "2026-01-15T03:00:00Z", null);
        fixture.safetyCheck(p6, doctor1[1], "2026-01-15T02:30:00Z", "ALLOW", null, "[]");
        String p7 = locked(doctor1, "DT-26-0007", "2026-01-16T03:00:00Z", p6); // takes p6 over
        fixture.safetyCheck(p7, doctor1[1], "2026-01-16T02:30:00Z", "ALLOW", null, "[]");

        String outside = locked(doctor1, "DT-26-0008", "2026-05-01T03:00:00Z", null);
        fixture.safetyCheck(outside, doctor1[1], "2026-05-01T02:30:00Z", "ALLOW", null, "[]");
        fixture.prescription(fixture.openEncounter(fixture.patient("MALE", "1970-01-01"), doctor1[1]), doctor1[1],
                "DT-26-0009", "DRAFT", "2026-01-17T03:00:00Z", null);
    }

    @Test
    @DisplayName("Locked prescriptions are counted once, by their latest check; a missing check is a finding")
    void totals() {
        MedicationSafetyReportResponse report = service.generate(admin, FROM, TO, List.of(), null, null);

        assertThat(report.empty()).isFalse();
        assertThat(report.lockedPrescriptions()).isEqualTo(6); // not the draft, the one outside, nor the replaced p6
        assertThat(report.checkedPrescriptions()).isEqualTo(5);
        assertThat(report.missingCheckCount()).isEqualTo(1);
        assertThat(report.missingChecks()).singleElement().satisfies(m -> {
            assertThat(m.prescriptionCode()).isEqualTo("DT-26-0004");
            assertThat(m.doctorId()).isEqualTo(doctor2[1]);
        });
        assertThat(report.warnings().severe()).isEqualTo(1);   // the anaphylaxis card counts as severe
        assertThat(report.warnings().moderate()).isEqualTo(2);
        assertThat(report.warnings().mild()).isEqualTo(1);
        assertThat(report.unverifiedInteractions()).isEqualTo(1);
        assertThat(report.unresolvedSevere()).isEqualTo(1);    // p5: the old BLOCK of p1 was replaced, p5 was not
        assertThat(report.overrideCount()).isEqualTo(2);
        assertThat(report.overridesWithoutReason()).isZero();
        assertThat(report.overrides()).extracting("prescriptionCode", "justification")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("DT-26-0003", "Không có lựa chọn khác"),
                        org.assertj.core.groups.Tuple.tuple("DT-26-0002", "Dùng lâu năm, theo dõi INR"));
    }

    @Test
    @DisplayName("An interacting pair counts the same whichever way round it was written; doctors get a compliance rate")
    void pairsAndDoctors() {
        MedicationSafetyReportResponse report = service.generate(admin, FROM, TO, null, null, null);

        assertThat(report.topPairs().get(0).count()).isEqualTo(2);
        assertThat(report.topPairs().get(0).severity()).isEqualTo(DdiSeverity.MODERATE);
        assertThat(report.topPairs()).hasSize(2);
        assertThat(report.doctors()).filteredOn(d -> d.doctorId().equals(doctor1[1])).singleElement().satisfies(d -> {
            assertThat(d.lockedPrescriptions()).isEqualTo(4);
            assertThat(d.complianceRate()).isEqualTo(100.0);
        });
        assertThat(report.doctors()).filteredOn(d -> d.doctorId().equals(doctor2[1])).singleElement().satisfies(d -> {
            assertThat(d.missingCheckCount()).isEqualTo(1);
            assertThat(d.complianceRate()).isEqualTo(50.0);
        });
    }

    @Test
    @DisplayName("The severity filter narrows the figures taken from the warnings")
    void severityFilter() {
        MedicationSafetyReportResponse report = service.generate(admin, FROM, TO, List.of(DdiSeverity.MILD), null, null);

        assertThat(report.warnings().mild()).isEqualTo(1);
        assertThat(report.warnings().moderate()).isZero();
        assertThat(report.overrideCount()).isEqualTo(1);
        assertThat(report.topPairs()).singleElement().satisfies(p -> assertThat(p.severity()).isEqualTo(DdiSeverity.MILD));
        assertThat(report.lockedPrescriptions()).isEqualTo(6);
    }

    @Test
    @DisplayName("The doctor and medication filters limit the prescriptions; LIKE wildcards in the text are plain characters")
    void doctorAndMedicationFilters() {
        assertThat(service.generate(admin, FROM, TO, null, doctor2[1], null).lockedPrescriptions()).isEqualTo(2);
        assertThat(service.generate(admin, FROM, TO, null, null, "warf").lockedPrescriptions()).isEqualTo(1);
        assertThat(service.generate(admin, FROM, TO, null, null, "panadol").lockedPrescriptions()).isEqualTo(1);
        assertThat(service.generate(admin, FROM, TO, null, null, "MED-X").lockedPrescriptions()).isEqualTo(1);
        assertThat(service.generate(admin, FROM, TO, null, null, "%").empty()).isTrue();
    }

    @Test
    @DisplayName("A doctor only sees their own prescriptions, whatever doctor they ask for")
    void doctorSeesOnlyOwn() {
        Caller caller = new Caller(doctor1[0], "DOCTOR", List.of());

        MedicationSafetyReportResponse report = service.generate(caller, FROM, TO, null, doctor2[1], null);

        assertThat(report.lockedPrescriptions()).isEqualTo(4);
        assertThat(report.doctorId()).isEqualTo(doctor1[1]);
        assertThat(report.doctors()).singleElement().extracting("doctorId").isEqualTo(doctor1[1]);
    }

    @Test
    @DisplayName("A period with no locked prescription gives an empty report")
    void empty() {
        assertThat(service.generate(admin, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31), null, null, null)
                .empty()).isTrue();
    }
}
