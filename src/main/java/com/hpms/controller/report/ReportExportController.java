package com.hpms.controller.report;

import com.hpms.constant.ReportConstants;
import com.hpms.dto.request.report.ExportReportRequest;
import com.hpms.enums.ReportCode;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.encounter.Caller;
import com.hpms.service.report.ReportExportService;
import com.hpms.service.report.export.ExportedReport;
import jakarta.validation.Valid;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/**
 * Report export (UC-REPORT-06): administrators and doctors download a report as PDF or XLSX. The file is sent from
 * a temporary file that is deleted once the response has been read. The seal is also in the
 * {@code X-Report-SHA256} header. Nothing is cacheable.
 */
@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize(ReportConstants.ADMIN_OR_DOCTOR)
public class ReportExportController {

    public static final String HASH_HEADER = "X-Report-SHA256";

    private final ReportExportService service;

    public ReportExportController(ReportExportService service) {
        this.service = service;
    }

    @PostMapping("/{code}/export")
    public ResponseEntity<Resource> export(Caller caller, @PathVariable String code,
                                           @Valid @RequestBody ExportReportRequest request) throws IOException {
        ReportCode report = ReportCode.of(code).orElseThrow(() -> new AppException(ReportErrorCode.REPORT_UNKNOWN));
        ExportedReport file = service.export(caller, report, request);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(Files.size(file.file()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .header(HASH_HEADER, file.sha256())
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(new TemporaryFileResource(file.file().toFile()));
    }

    /** A file that deletes itself when its stream is closed, so no report is left on the server's disk. */
    private static final class TemporaryFileResource extends FileSystemResource {

        TemporaryFileResource(File file) {
            super(file);
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return new FilterInputStream(super.getInputStream()) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        Files.deleteIfExists(getFile().toPath());
                    }
                }
            };
        }
    }
}
