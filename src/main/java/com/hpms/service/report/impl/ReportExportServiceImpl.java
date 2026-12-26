package com.hpms.service.report.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.request.report.ExportReportRequest;
import com.hpms.entity.analytics.ReportExportLog;
import com.hpms.enums.ReportCode;
import com.hpms.enums.ReportFormat;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.analytics.ReportExportLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.ReportExportService;
import com.hpms.service.report.export.ExportedReport;
import com.hpms.service.report.export.ReportDocument;
import com.hpms.service.report.export.ReportDocumentFactory;
import com.hpms.service.report.export.ReportExporter;
import com.hpms.service.report.export.ReportMeta;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ReportExportServiceImpl implements ReportExportService {

    private static final Logger log = LoggerFactory.getLogger(ReportExportServiceImpl.class);
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC);
    private static final char CELL_SEPARATOR = '\u001f';
    private static final char ROW_SEPARATOR = '\u001e';

    private final ReportDocumentFactory documents;
    private final Map<ReportFormat, ReportExporter> exporters;
    private final ReportExportLogRepository logRepository;
    private final UserAccountRepository userRepository;
    private final AccountAuditRecorder audit;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String hospitalName;
    private final TransactionTemplate snapshot;
    private final TransactionTemplate record;
    private final TransactionTemplate recordFailure;

    public ReportExportServiceImpl(ReportDocumentFactory documents, List<ReportExporter> exporters,
                                   ReportExportLogRepository logRepository, UserAccountRepository userRepository,
                                   AccountAuditRecorder audit, ObjectMapper objectMapper, Clock clock,
                                   PlatformTransactionManager transactionManager,
                                   @Value(ReportConstants.HOSPITAL_NAME_PROPERTY) String hospitalName) {
        this.documents = documents;
        this.exporters = exporters.stream().collect(Collectors.toMap(ReportExporter::format, Function.identity()));
        this.logRepository = logRepository;
        this.userRepository = userRepository;
        this.audit = audit;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.hospitalName = hospitalName;
        // one consistent snapshot for the two reads of a report (to hash it, then to write it); the report services
        // join this transaction, so they cannot be read-only here: the ones that audit what they read write to it
        this.snapshot = new TransactionTemplate(transactionManager);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.record = new TransactionTemplate(transactionManager);
        this.recordFailure = new TransactionTemplate(transactionManager);
        this.recordFailure.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public ExportedReport export(Caller caller, ReportCode report, ExportReportRequest request) {
        if (!report.mayBeExportedBy(caller.role())) {
            throw new AppException(ReportErrorCode.EXPORT_FORBIDDEN);
        }
        long started = System.nanoTime();
        Instant now = clock.instant();
        ReportFormat format = request.format();
        String fileName = report.code() + "_" + FILE_STAMP.format(now) + "." + format.extension();
        Path[] written = new Path[1];
        try {
            // Read and hash in a single pass inside the REPEATABLE_READ snapshot, then release the DB connection
            // before serializing XLSX/PDF to disk so large exports never double-query or hold Hikari open during I/O (RT-06).
            HashedDocument hashed = snapshot.execute(status -> {
                ReportDocument document = documents.build(report, request, caller);
                return hashAndMaterialize(document, caller.userId(), now.toString());
            });
            Sealed sealed = writeFile(hashed, caller.userId(), now.toString(), format);
            written[0] = sealed.file();
            int duration = (int) ((System.nanoTime() - started) / 1_000_000);
            String exportId = "rpt_" + UUID.randomUUID();
            record.executeWithoutResult(status -> {
                logRepository.save(logOf(exportId, report, caller, now, request, format, fileName, sealed.rows(),
                        sealed.sha256(), ReportConstants.EXPORT_STATUS_COMPLETED, duration));
                audit.record(caller.userId(), AuditConstants.ACTION_EXPORT, AuditConstants.ENTITY_REPORT_EXPORT,
                        exportId, AuditJson.object().put("report", report.code()).put("format", format.name())
                                .put("rows", String.valueOf(sealed.rows())).put("sha256", sealed.sha256()).build());
            });
            return new ExportedReport(sealed.file(), fileName, format.contentType(), sealed.sha256(), sealed.rows());
        } catch (AppException refusal) {
            // a refused or invalid request is not a failed export: nothing was made, and the report answers for itself
            deleteQuietly(written[0]);
            throw refusal;
        } catch (RuntimeException failure) {
            deleteQuietly(written[0]);
            log.error("Export of {} as {} failed", report.code(), format, failure);
            recordFailure(report, caller, now, request, format, fileName, (int) ((System.nanoTime() - started) / 1_000_000));
            throw new AppException(ReportErrorCode.EXPORT_FAILED, failure);
        }
    }

    private Sealed writeFile(HashedDocument hashed, String userId, String generatedAt, ReportFormat format) {
        ReportMeta meta = new ReportMeta(hospitalName, userId, generatedAt, hashed.sha256());
        Path file = null;
        try {
            file = Files.createTempFile("hpms-report-", "." + format.extension());
            try (OutputStream out = Files.newOutputStream(file)) {
                exporters.get(format).write(hashed.document(), meta, out);
            }
            return new Sealed(file, hashed.sha256(), hashed.rows());
        } catch (IOException e) {
            deleteQuietly(file);
            throw new UncheckedIOException(e);
        }
    }

    private record HashedDocument(ReportDocument document, String sha256, int rows) {
    }

    /**
     * Computes SHA-256 over code, user, timestamp, filters, and every cell while buffering each section's rows once,
     * so exporters write from memory outside the database transaction instead of re-querying paged sources.
     */
    private static HashedDocument hashAndMaterialize(ReportDocument document, String userId, String generatedAt) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, document.code(), userId, generatedAt);
            document.filters().forEach(f -> update(digest, f));
            List<ReportDocument.Section> cachedSections = new java.util.ArrayList<>(document.sections().size());
            int totalRows = 0;
            for (ReportDocument.Section section : document.sections()) {
                update(digest, section.title());
                section.headers().forEach(h -> update(digest, h));
                List<List<Object>> buffered = new java.util.ArrayList<>();
                Iterator<List<Object>> rows = section.rows().get();
                while (rows.hasNext()) {
                    List<Object> row = rows.next();
                    buffered.add(row);
                    for (Object cell : row) {
                        update(digest, String.valueOf(cell));
                        digest.update((byte) CELL_SEPARATOR);
                    }
                    digest.update((byte) ROW_SEPARATOR);
                    totalRows++;
                }
                cachedSections.add(ReportDocument.Section.of(section.title(), section.headers(), buffered));
            }
            ReportDocument materialized = new ReportDocument(
                    document.code(), document.title(), document.filters(), cachedSections);
            return new HashedDocument(materialized, HexFormat.of().formatHex(digest.digest()), totalRows);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static void update(MessageDigest digest, String... values) {
        for (String value : values) {
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ROW_SEPARATOR);
        }
    }

    private void recordFailure(ReportCode report, Caller caller, Instant now, ExportReportRequest request,
                               ReportFormat format, String fileName, int duration) {
        try {
            String exportId = "rpt_" + UUID.randomUUID();
            recordFailure.executeWithoutResult(status -> logRepository.save(logOf(exportId, report, caller, now,
                    request, format, fileName, 0, null, ReportConstants.EXPORT_STATUS_FAILED, duration)));
            audit.recordRefusal(caller.userId(), AuditConstants.ACTION_EXPORT, AuditConstants.ENTITY_REPORT_EXPORT,
                    exportId, AuditJson.object().put("report", report.code()).put("format", format.name())
                            .put("reason", "EXPORT_FAILED").build());
        } catch (RuntimeException secondary) {
            log.error("The failed export of {} could not be recorded", report.code(), secondary);
        }
    }

    private ReportExportLog logOf(String exportId, ReportCode report, Caller caller, Instant now,
                                  ExportReportRequest request, ReportFormat format, String fileName, long rows,
                                  String sha256, String status, int duration) {
        return ReportExportLog.builder()
                .reportExportId(exportId)
                .reportCode(report.code())
                .reportName(report.title())
                .generatedByUser(userRepository.getReferenceById(caller.userId()))
                .generatedAt(now)
                .filterCriteriaJson(objectMapper.writeValueAsString(request))
                .outputFormat(format.name())
                .fileName(fileName)
                .rowCount(rows)
                .sha256Hash(sha256)
                .status(status)
                .durationMs(duration)
                .build();
    }

    private static void deleteQuietly(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // a leftover temporary file is cleaned up by the operating system
            }
        }
    }

    private static final class Counter {
        private long rows;
    }

    private record Sealed(Path file, String sha256, long rows) {
    }
}
