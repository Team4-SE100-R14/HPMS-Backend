package com.hpms.enums;

/** How UC-REPORT-01A groups its figures over time: by month ({@code YYYY-MM}) or by year ({@code YYYY}). */
public enum ReportAggregation {
    MONTH("YYYY-MM"),
    YEAR("YYYY");

    private final String sqlPattern;

    ReportAggregation(String sqlPattern) {
        this.sqlPattern = sqlPattern;
    }

    /** The {@code to_char} pattern that gives the label of a period. */
    public String sqlPattern() {
        return sqlPattern;
    }
}
