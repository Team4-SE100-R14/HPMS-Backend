package com.hpms.service.report.impl;

import com.hpms.dto.request.report.ExportReportRequest;
import com.hpms.dto.response.report.MedicationSafetyReportResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.enums.ReportCode;
import com.hpms.enums.ReportFormat;
import com.hpms.repository.analytics.ReportExportLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.AuditLogReportService;
import com.hpms.service.report.BedCapacityReportService;
import com.hpms.service.report.IcdFrequencyReportService;
import com.hpms.service.report.MedicationSafetyReportService;
import com.hpms.service.report.PatientVolumeReportService;
import com.hpms.service.report.VitalTrendReportService;
import com.hpms.service.report.export.ExportedReport;
import com.hpms.service.report.export.ReportDocument;
import com.hpms.service.report.export.ReportDocumentFactory;
import com.hpms.service.report.export.ReportExporter;
import com.hpms.service.report.export.ReportMeta;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportExportServiceImplTest {

    @Mock private ReportDocumentFactory documents;
    @Mock private ReportExportLogRepository logRepository;
    @Mock private UserAccountRepository userRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager txManager;

    @Mock private PatientVolumeReportService volumeService;
    @Mock private BedCapacityReportService bedService;
    @Mock private IcdFrequencyReportService icdService;
    @Mock private VitalTrendReportService vitalService;
    @Mock private MedicationSafetyReportService safetyService;
    @Mock private AuditLogReportService auditLogService;

    @Test
    @DisplayName("RT-06: export reads paged section rows exactly once, hashes them, and writes outside DB transaction")
    void exportReadsSectionRowsOnlyOnce() throws IOException {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(userRepository.getReferenceById("usr_admin"))
                .thenReturn(UserAccount.builder().userId("usr_admin").build());

        AtomicInteger rowSupplierCalls = new AtomicInteger();
        ReportDocument.Section lazySection = new ReportDocument.Section(
                "Nhật ký kiểm toán",
                List.of("Mã", "Hành động"),
                () -> {
                    rowSupplierCalls.incrementAndGet();
                    return List.<List<Object>>of(
                            List.of("LOG-1", "VIEW"),
                            List.of("LOG-2", "EXPORT")).iterator();
                });
        ReportDocument doc = new ReportDocument("UC-REPORT-05", "Audit", List.of("Từ ngày: 2026-10-01"),
                List.of(lazySection));

        Caller caller = new Caller("usr_admin", "ADMIN", List.of("ROLE_ADMIN"));
        ExportReportRequest request = new ExportReportRequest(
                ReportFormat.XLSX, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 10),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        when(documents.build(ReportCode.AUDIT_LOGS, request, caller)).thenReturn(doc);

        AtomicInteger writtenRows = new AtomicInteger();
        ReportExporter stubExporter = new ReportExporter() {
            @Override public ReportFormat format() { return ReportFormat.XLSX; }
            @Override public void write(ReportDocument d, ReportMeta meta, OutputStream out) throws IOException {
                d.sections().forEach(s -> s.rows().get().forEachRemaining(r -> writtenRows.incrementAndGet()));
                out.write(("sha=" + meta.sha256()).getBytes(StandardCharsets.UTF_8));
            }
        };

        ReportExportServiceImpl service = new ReportExportServiceImpl(
                documents, List.of(stubExporter), logRepository, userRepository, audit, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-10-10T03:00:00Z"), ZoneOffset.UTC), txManager, "HPMS Hospital");

        ExportedReport result = service.export(caller, ReportCode.AUDIT_LOGS, request);
        try {
            assertThat(rowSupplierCalls.get()).isEqualTo(1);
            assertThat(writtenRows.get()).isEqualTo(2);
            assertThat(result.rows()).isEqualTo(2);
            assertThat(result.sha256()).hasSize(64);
        } finally {
            Files.deleteIfExists(result.file());
        }
    }

    @Test
    @DisplayName("RT-04: medication safety export prepends truncation disclosure row when total exceeds capped list")
    void medicationSafetyExportIncludesTruncationDisclosure() {
        Caller caller = new Caller("usr_admin", "ADMIN", List.of("ROLE_ADMIN"));
        LocalDate from = LocalDate.of(2026, 10, 1);
        LocalDate to = LocalDate.of(2026, 10, 10);
        MedicationSafetyReportResponse response = new MedicationSafetyReportResponse(
                from, to, List.of(), null, null, Instant.parse("2026-10-10T03:00:00Z"), false,
                300, 290, 250, 0,
                new MedicationSafetyReportResponse.WarningCounts(0, 10, 5), 0,
                250, 0, 0,
                List.of(new MedicationSafetyReportResponse.OverrideCase(
                        "DT-1", "NV-1", "BS A", null, "Lý do", Instant.parse("2026-10-09T03:00:00Z"))),
                List.of(),
                List.of(),
                List.of(new MedicationSafetyReportResponse.MissingCheck(
                        "DT-2", "NV-1", "BS A", Instant.parse("2026-10-09T03:00:00Z"))));
        when(safetyService.generate(caller, from, to, null, null, null)).thenReturn(response);

        ReportDocumentFactory factory = new ReportDocumentFactory(
                volumeService, bedService, icdService, vitalService, safetyService, auditLogService);
        ExportReportRequest request = new ExportReportRequest(
                ReportFormat.XLSX, from, to,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        ReportDocument built = factory.build(ReportCode.MEDICATION_SAFETY, request, caller);
        ReportDocument.Section overridesSection = built.sections().stream()
                .filter(s -> s.title().equals("Ghi đè cảnh báo")).findFirst().orElseThrow();
        ReportDocument.Section missingSection = built.sections().stream()
                .filter(s -> s.title().equals("Đơn khoá thiếu kết quả kiểm tra an toàn")).findFirst().orElseThrow();

        List<Object> firstOverrideRow = overridesSection.rows().get().next();
        List<Object> firstMissingRow = missingSection.rows().get().next();
        assertThat(firstOverrideRow.get(0)).isEqualTo("LƯU Ý CẮT NGẮN");
        assertThat(String.valueOf(firstOverrideRow.get(4))).contains("1 / 250");
        assertThat(firstMissingRow.get(0)).isEqualTo("LƯU Ý CẮT NGẮN");
        assertThat(String.valueOf(firstMissingRow.get(2))).contains("1 / 250");
    }
}
