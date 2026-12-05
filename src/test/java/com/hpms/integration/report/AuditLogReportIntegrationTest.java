package com.hpms.integration.report;

import com.hpms.dto.response.report.AuditLogDetail;
import com.hpms.dto.response.report.AuditLogItem;
import com.hpms.exception.AppException;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.AuditLogReportService;
import com.hpms.service.report.AuditLogReportService.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** UC-REPORT-05 against a real PostgreSQL. */
class AuditLogReportIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 1, 31);

    @Autowired private AuditLogReportService service;
    @Autowired private JdbcTemplate jdbc;

    private ReportIntegrationFixture fixture;
    private String[] inA;   // a doctor of DEP_A: userId, staffId
    private String[] inB;   // a nurse of DEP_B
    private final Caller admin = new Caller("usr_admin", "ADMIN", List.of());
    private String sensitiveId;
    private String bRowId;

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
        fixture.department("DEP_A", "OUTPATIENT");
        fixture.department("DEP_B", "OUTPATIENT");
        inA = fixture.staff("DOCTOR");
        inB = fixture.staff("NURSE");
        fixture.staffDepartment(inA[1], "DEP_A");
        fixture.staffDepartment(inB[1], "DEP_B");
        fixture.audit(inA[0], "2026-01-05T03:00:00Z", "VIEW", "health_record", "BN-26-0001", "SUCCESS", null);
        sensitiveId = fixture.audit(inA[0], "2026-01-06T03:00:00Z", "UPDATE", "patient", "BN-26-0001", "SUCCESS",
                "{\"password\":\"hunter2\",\"note\":\"CCCD 012345678901 da kiem tra\",\"nested\":{\"apiToken\":\"abc\","
                        + "\"field\":{\"from\":\"a\",\"to\":\"b\"}}}");
        bRowId = fixture.audit(inB[0], "2026-01-07T03:00:00Z", "LOGIN", "auth.login", null, "FAILURE", null);
        fixture.audit(null, "2026-01-08T03:00:00Z", "LOGIN", "auth.login", null, "FAILURE", null); // unknown user
        fixture.audit(inA[0], "2026-02-05T03:00:00Z", "VIEW", "health_record", "BN-26-0009", "SUCCESS", null); // outside
    }

    private Filter filter(String actor, String action, String entity, String target, String outcome) {
        return new Filter(FROM, TO, actor, action, entity, target, outcome);
    }

    private Page<AuditLogItem> adminSearch(Filter filter) {
        return service.search(admin, filter, PageRequest.of(0, 50));
    }

    private static void assertCode(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("An administrator sees every entry of the period, newest first, and the page size is respected")
    void adminSeesAll() {
        Page<AuditLogItem> all = adminSearch(filter(null, null, null, null, null));

        assertThat(all.getTotalElements()).isEqualTo(4);
        assertThat(all.getContent()).extracting(AuditLogItem::actionType)
                .containsExactly("LOGIN", "LOGIN", "UPDATE", "VIEW");
        assertThat(all.getContent().get(2).hasDetail()).isTrue();
        assertThat(all.getContent().get(3).actorStaffId()).isEqualTo(inA[1]);

        Page<AuditLogItem> second = service.search(admin, filter(null, null, null, null, null), PageRequest.of(1, 3));
        assertThat(second.getContent()).hasSize(1);
        assertThat(second.getTotalElements()).isEqualTo(4);
    }

    @Test
    @DisplayName("Each filter narrows the list; an actor is found by user id, username or staff code")
    void filters() {
        String username = jdbc.queryForObject("SELECT username FROM user_account WHERE user_id = ?", String.class, inA[0]);

        assertThat(adminSearch(filter(null, "VIEW", null, null, null)).getTotalElements()).isEqualTo(1);
        assertThat(adminSearch(filter(null, null, null, null, "FAILURE")).getTotalElements()).isEqualTo(2);
        assertThat(adminSearch(filter(null, null, "patient", null, null)).getTotalElements()).isEqualTo(1);
        assertThat(adminSearch(filter(null, null, null, "BN-26-0001", null)).getTotalElements()).isEqualTo(2);
        for (String actor : new String[] {inA[0], username, inA[1]}) {
            assertThat(adminSearch(filter(actor, null, null, null, null)).getTotalElements()).isEqualTo(2);
        }
        assertThat(adminSearch(filter("nobody", null, null, null, null)).isEmpty()).isTrue();
    }

    @Test
    @DisplayName("A doctor or nurse only sees what staff of their own departments did")
    void scope() {
        Caller doctorA = new Caller(inA[0], "DOCTOR", List.of("DEP_A"));
        Caller nurseB = new Caller(inB[0], "NURSE", List.of("DEP_B"));
        Caller both = new Caller(inA[0], "DOCTOR", List.of("DEP_A", "DEP_B"));

        assertThat(service.search(doctorA, filter(null, null, null, null, null), PageRequest.of(0, 50)).getContent())
                .extracting(AuditLogItem::actorUserId).containsOnly(inA[0]).hasSize(2);
        assertThat(service.search(nurseB, filter(null, null, null, null, null), PageRequest.of(0, 50)).getContent())
                .extracting(AuditLogItem::logId).containsExactly(bRowId);
        assertThat(service.search(both, filter(null, null, null, null, null), PageRequest.of(0, 50))
                .getTotalElements()).isEqualTo(3); // never the entry of the unknown user
    }

    @Test
    @DisplayName("Asking for an actor outside the departments is a 403; a caller with no department is a 403")
    void scopeRefusals() {
        Caller doctorA = new Caller(inA[0], "DOCTOR", List.of("DEP_A"));

        assertCode(() -> service.search(doctorA, filter(inB[1], null, null, null, null), PageRequest.of(0, 50)),
                "RPT_009");
        assertCode(() -> service.search(new Caller(inA[0], "DOCTOR", List.of()),
                filter(null, null, null, null, null), PageRequest.of(0, 50)), "RPT_009");
        // an actor that does not exist is just an empty answer
        assertThat(service.search(doctorA, filter("nobody", null, null, null, null), PageRequest.of(0, 50)).isEmpty())
                .isTrue();
    }

    @Test
    @DisplayName("The detail masks secrets and identity numbers at any depth and keeps the rest")
    void detailIsSanitised() {
        AuditLogDetail detail = service.detail(admin, sensitiveId);

        String json = detail.changeDiff().toString();
        assertThat(json).doesNotContain("hunter2").doesNotContain("012345678901").doesNotContain("abc");
        assertThat(detail.changeDiff().get("password").asString()).isEqualTo("***");
        assertThat(detail.changeDiff().get("note").asString()).isEqualTo("CCCD *** da kiem tra");
        assertThat(detail.changeDiff().get("nested").get("field").get("to").asString()).isEqualTo("b");
        assertThat(detail.entry().logId()).isEqualTo(sensitiveId);
    }

    @Test
    @DisplayName("An entry without a diff has none, and an entry outside the scope looks like a missing one")
    void detailRules() {
        assertThat(service.detail(admin, bRowId).changeDiff()).isNull();
        assertCode(() -> service.detail(new Caller(inA[0], "DOCTOR", List.of("DEP_A")), bRowId), "RPT_010");
        assertCode(() -> service.detail(admin, "log_nope"), "RPT_010");
    }

    @Test
    @DisplayName("A bad period or filter value is refused")
    void invalid() {
        assertCode(() -> service.search(admin, new Filter(TO, FROM, null, null, null, null, null),
                PageRequest.of(0, 50)), "RPT_001");
        assertCode(() -> adminSearch(filter(null, "Xem", null, null, null)), "RPT_004");
        assertCode(() -> adminSearch(filter(null, null, null, null, "OK")), "RPT_004");
    }
}
