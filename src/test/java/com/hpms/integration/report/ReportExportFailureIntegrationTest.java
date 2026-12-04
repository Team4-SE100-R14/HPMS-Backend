package com.hpms.integration.report;

import com.hpms.dto.request.report.ExportReportRequest;
import com.hpms.enums.ReportCode;
import com.hpms.enums.ReportFormat;
import com.hpms.exception.AppException;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.ReportExportService;
import com.hpms.service.report.export.XlsxReportExporter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/** UC-REPORT-06 E-02: a file that cannot be made is never sent, and the failure is recorded. */
class ReportExportFailureIntegrationTest extends AbstractIntegrationTest {

    @Autowired private ReportExportService service;
    @Autowired private JdbcTemplate jdbc;
    @MockitoSpyBean private XlsxReportExporter xlsx;

    @Test
    @DisplayName("A writer that fails leaves no temporary file, records a FAILED export and answers RPT_013")
    void failure() throws Exception {
        var fixture = new ReportIntegrationFixture(jdbc);
        Caller admin = new Caller(fixture.staff("ADMIN")[0], "ADMIN", List.of());
        doThrow(new IOException("disk full")).when(xlsx).write(any(), any(), any());
        ExportReportRequest request = new ExportReportRequest(ReportFormat.XLSX, LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31), null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null);
        long before = reportFiles();

        assertThatThrownBy(() -> service.export(admin, ReportCode.PATIENT_VOLUME, request))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_013"));

        assertThat(reportFiles()).isEqualTo(before);
        assertThat(jdbc.queryForMap("SELECT status, sha256_hash, row_count FROM report_export_log"))
                .containsEntry("status", "FAILED").containsEntry("sha256_hash", null).containsEntry("row_count", 0L);
        assertThat(jdbc.queryForList("SELECT outcome FROM system_audit_log WHERE action_type = 'EXPORT'", String.class))
                .containsExactly("FAILURE");
    }

    private static long reportFiles() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return files.filter(p -> p.getFileName().toString().startsWith("hpms-report-")).count();
        }
    }
}
