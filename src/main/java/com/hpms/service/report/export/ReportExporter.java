package com.hpms.service.report.export;

import com.hpms.enums.ReportFormat;

import java.io.IOException;
import java.io.OutputStream;

/** Writes a report to a file format, a table at a time, without holding a whole table in memory. */
public interface ReportExporter {

    ReportFormat format();

    void write(ReportDocument document, ReportMeta meta, OutputStream out) throws IOException;
}
