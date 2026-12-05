package com.hpms.service.report.export;

import com.hpms.constant.ReportConstants;
import com.hpms.enums.ReportFormat;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Iterator;
import java.util.List;

/**
 * PDF through OpenPDF, written straight to the stream: a table is added in chunks of rows and each chunk is flushed
 * to the file, so a table of any length needs no more memory than a page. The font is the Liberation Sans that
 * OpenPDF carries, embedded, because the standard PDF fonts cannot draw Vietnamese. Every page ends with the seal line.
 */
@Component
public class PdfReportExporter implements ReportExporter {

    private static final String FONT_RESOURCE = "/font-fallback/LiberationSans-Regular.ttf";

    @Override
    public ReportFormat format() {
        return ReportFormat.PDF;
    }

    @Override
    public void write(ReportDocument document, ReportMeta meta, OutputStream out) throws IOException {
        BaseFont base = loadFont();
        Font title = new Font(base, 14);
        Font heading = new Font(base, 11);
        Font body = new Font(base, 8);
        Font small = new Font(base, 6);

        Document pdf = new Document(PageSize.A4.rotate(), 28, 28, 32, 44);
        try {
            PdfWriter writer = PdfWriter.getInstance(pdf, out);
            writer.setPageEvent(new FooterEvent(meta.footer(), small));
            pdf.addTitle(document.title());
            pdf.addAuthor(meta.userId());
            pdf.addCreator(meta.hospitalName());
            pdf.addSubject(meta.footer());
            pdf.open();

            pdf.add(new Paragraph(meta.hospitalName(), body));
            pdf.add(new Paragraph(document.code() + " - " + document.title(), title));
            for (String filter : document.filters()) {
                pdf.add(new Paragraph(filter, body));
            }
            pdf.add(new Paragraph(meta.footer(), small));
            for (ReportDocument.Section section : document.sections()) {
                Paragraph caption = new Paragraph(section.title(), heading);
                caption.setSpacingBefore(12);
                caption.setSpacingAfter(4);
                pdf.add(caption);
                writeTable(pdf, section, body);
            }
            pdf.close();
        } catch (DocumentException e) {
            throw new IOException("The PDF could not be written", e);
        }
    }

    private static void writeTable(Document pdf, ReportDocument.Section section, Font body) throws DocumentException {
        int columns = section.headers().size();
        PdfPTable table = newTable(columns, section.headers(), body);
        Iterator<List<Object>> rows = section.rows().get();
        int pending = 0;
        while (rows.hasNext()) {
            for (Object cell : rows.next()) {
                table.addCell(new PdfPCell(new Phrase(cell == null ? "" : cell.toString(), body)));
            }
            if (++pending == ReportConstants.PDF_CHUNK_ROWS) {
                flush(pdf, table);
                pending = 0;
            }
        }
        if (pending > 0 || table.getRows().size() > 0) {
            pdf.add(table);
        }
    }

    private static PdfPTable newTable(int columns, List<String> headers, Font body) {
        PdfPTable table = new PdfPTable(columns);
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        for (String header : headers) {
            PdfPCell cell = new PdfPCell(new Phrase(header, body));
            cell.setBackgroundColor(new Color(0xE5, 0xE7, 0xEB));
            cell.setHorizontalAlignment(Element.ALIGN_LEFT);
            table.addCell(cell);
        }
        return table;
    }

    /** Writes the rows gathered so far and empties the table, keeping the header for the pages that follow. */
    private static void flush(Document pdf, PdfPTable table) throws DocumentException {
        pdf.add(table);
        table.deleteBodyRows();
        table.setSkipFirstHeader(true);
    }

    private static BaseFont loadFont() throws IOException {
        try (InputStream in = PdfReportExporter.class.getResourceAsStream(FONT_RESOURCE)) {
            if (in == null) {
                throw new IOException("The embedded PDF font is missing: " + FONT_RESOURCE);
            }
            return BaseFont.createFont("LiberationSans-Regular.ttf", BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true,
                    in.readAllBytes(), null);
        } catch (DocumentException e) {
            throw new IOException("The PDF font could not be loaded", e);
        }
    }

    /** Prints the seal line and the page number at the foot of every page. */
    private static final class FooterEvent extends PdfPageEventHelper {
        private final String footer;
        private final Font font;

        FooterEvent(String footer, Font font) {
            this.footer = footer;
            this.font = font;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte canvas = writer.getDirectContent();
            ColumnText.showTextAligned(canvas, Element.ALIGN_LEFT, new Phrase(footer, font), document.left(), 22, 0);
            ColumnText.showTextAligned(canvas, Element.ALIGN_RIGHT,
                    new Phrase(String.valueOf(writer.getPageNumber()), font), document.right(), 22, 0);
        }
    }
}
