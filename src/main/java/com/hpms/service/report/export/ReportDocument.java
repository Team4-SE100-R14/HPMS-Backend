package com.hpms.service.report.export;

import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/**
 * A report as the exporters see it: a title, the filters it was run with and its tables. A table's rows come from a
 * supplier that can be called again, because the export reads them twice: once to hash them and once to write them.
 * A long table (the audit trail) supplies its rows lazily, a page at a time.
 */
public record ReportDocument(String code, String title, List<String> filters, List<Section> sections) {

    /** A table. A cell is text or a number. */
    public record Section(String title, List<String> headers, Supplier<Iterator<List<Object>>> rows) {

        public static Section of(String title, List<String> headers, List<List<Object>> rows) {
            return new Section(title, headers, rows::iterator);
        }
    }
}
