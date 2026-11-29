package com.hpms.constant;

import java.time.Duration;

/**
 * Electronic prescriptions (REQ-PRES-01, REQ-PRES-02).
 */
public final class PrescriptionConstants {

    private PrescriptionConstants() {
    }

    /** A prescription is numbered {@code DT-YY-xxxx}; the number is its identifier and its code. */
    public static final String PRESCRIPTION_CODE_PREFIX = "DT";

    /**
     * A line is numbered after its prescription, {@code CTDT-DT-26-0087-0001}: it has no yearly sequence of its own
     * (that one stops at 9999), and the lines of a prescription sort in the order they were written.
     */
    public static final String DETAIL_ID_PREFIX = "CTDT-";

    /** Length of the dosage, the route and the usage of a line, once the edges are trimmed. */
    public static final int LINE_TEXT_MIN = 2;
    public static final int LINE_TEXT_MAX = 255;

    /** Longest instruction of the doctor on a prescription. */
    public static final int INSTRUCTIONS_MAX = 500;

    /** The most lines one prescription takes in one request; far above any real prescription, it only bounds the request. */
    public static final int MAX_LINES_PER_PRESCRIPTION = 50;

    /** The medication search: letters or digits needed to start, how many suggestions, how long the catalog is kept. */
    public static final int SEARCH_MIN_LENGTH = 2;
    public static final int SEARCH_DEFAULT_LIMIT = 10;
    public static final int SEARCH_MAX_LIMIT = 20;
    public static final Duration CATALOG_REFRESH = Duration.ofMinutes(10);

    public static final String SEARCH_FOUND_MESSAGE = "Kết quả tìm thuốc trong danh mục";
    public static final String SEARCH_NOT_FOUND_MESSAGE =
            "Không tìm thấy thuốc nào trong danh mục khớp với từ khóa. Vui lòng kiểm tra chính tả hoặc hoạt chất.";
    public static final String SEARCH_TOO_SHORT_MESSAGE =
            "Từ khóa tìm thuốc phải có ít nhất " + SEARCH_MIN_LENGTH + " ký tự chữ hoặc số";

    /** Safety check identifier prefixes and length limits (UC-PRES-04.3, UC-PRES-04.4, UC-PRES-04.5). */
    public static final String SAFETY_CHECK_CODE_PREFIX = "KTAT";
    public static final String INTERACTION_CODE_PREFIX = "TT";
    public static final int JUSTIFICATION_MIN_LENGTH = 5;
    public static final int JUSTIFICATION_MAX_LENGTH = 1000;

    /** System decisions for medication safety evaluation. */
    public static final String DECISION_ALLOW = "ALLOW";
    public static final String DECISION_WARNING = "WARNING";
    public static final String DECISION_BLOCK = "BLOCK";

    /** Result and severity values for allergy and DDI checks. */
    public static final String RESULT_PASSED = "PASSED";
    public static final String RESULT_CONFLICT = "CONFLICT";
    public static final String SEVERITY_NONE = "NONE";
    public static final String SEVERITY_MILD = "MILD";
    public static final String SEVERITY_MODERATE = "MODERATE";
    public static final String SEVERITY_SEVERE = "SEVERE";
}
