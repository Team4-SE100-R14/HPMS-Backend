package com.hpms.service.report.export;

import java.nio.file.Path;

/** A finished export waiting in a temporary file. The caller sends it and deletes it. */
public record ExportedReport(Path file, String fileName, String contentType, String sha256, long rows) {
}
