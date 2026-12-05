package com.hpms.service.report.export;

import com.hpms.constant.ReportConstants;
import com.hpms.enums.ReportFormat;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * XLSX through POI's streaming workbook: only a window of rows is in memory, so a table of any length is written.
 * The first sheet holds the hospital, the title, the filters and the seal; every sheet ends with the seal line. A table
 * longer than one sheet can hold continues on the next. Text goes in as text cells, so a value that starts with
 * {@code =} is never run as a formula.
 */
@Component
public class XlsxReportExporter implements ReportExporter {

    private static final int WINDOW = 100;

    @Override
    public ReportFormat format() {
        return ReportFormat.XLSX;
    }

    @Override
    public void write(ReportDocument document, ReportMeta meta, OutputStream out) throws IOException {
        SXSSFWorkbook workbook = new SXSSFWorkbook(WINDOW);
        try {
            var properties = workbook.getXSSFWorkbook().getProperties().getCoreProperties();
            properties.setCreator(meta.userId());
            properties.setTitle(document.title());
            properties.setDescription(meta.footer());

            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle header = workbook.createCellStyle();
            header.setFont(bold);

            Set<String> names = new HashSet<>();
            Sheet info = workbook.createSheet(sheetName("Thông tin", names));
            int r = 0;
            for (String line : List.of(meta.hospitalName(), document.code() + " - " + document.title())) {
                info.createRow(r++).createCell(0).setCellValue(line);
            }
            for (String filter : document.filters()) {
                info.createRow(r++).createCell(0).setCellValue(filter);
            }
            info.createRow(r++).createCell(0).setCellValue(meta.footer());

            for (ReportDocument.Section section : document.sections()) {
                writeSection(workbook, section, meta, header, names);
            }
            workbook.write(out);
        } finally {
            workbook.dispose();
            workbook.close();
        }
    }

    private static void writeSection(SXSSFWorkbook workbook, ReportDocument.Section section, ReportMeta meta,
                                     CellStyle header, Set<String> names) {
        Sheet sheet = null;
        int rowIndex = 0;
        int part = 1;
        Iterator<List<Object>> rows = section.rows().get();
        do {
            if (sheet == null) {
                sheet = workbook.createSheet(sheetName(part == 1 ? section.title() : section.title() + " " + part,
                        names));
                rowIndex = 0;
                Row head = sheet.createRow(rowIndex++);
                for (int c = 0; c < section.headers().size(); c++) {
                    var cell = head.createCell(c);
                    cell.setCellValue(section.headers().get(c));
                    cell.setCellStyle(header);
                }
            }
            if (rows.hasNext()) {
                Row row = sheet.createRow(rowIndex++);
                List<Object> cells = rows.next();
                for (int c = 0; c < cells.size(); c++) {
                    Object value = cells.get(c);
                    if (value instanceof Number number) {
                        row.createCell(c).setCellValue(number.doubleValue());
                    } else if (value != null) {
                        row.createCell(c).setCellValue(value.toString());
                    }
                }
            }
            if (!rows.hasNext() || rowIndex >= ReportConstants.SHEET_ROW_LIMIT) {
                sheet.createRow(rowIndex + 1).createCell(0).setCellValue(meta.footer());
                sheet = null;
                part++;
            }
        } while (sheet != null || rows.hasNext());
    }

    /** A legal, unique sheet name: at most 31 characters and none of {@code []:*?/\}. */
    private static String sheetName(String title, Set<String> used) {
        String base = title.replaceAll("[\\[\\]:*?/\\\\]", " ").strip();
        base = base.length() > 28 ? base.substring(0, 28) : base;
        String name = base;
        for (int i = 2; !used.add(name.toLowerCase()); i++) {
            name = base + " " + i;
        }
        return name;
    }
}
