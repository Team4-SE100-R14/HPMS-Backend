package com.hpms.constant;

import com.hpms.enums.DdiSeverity;
import com.hpms.enums.SafetyCheckResult;
import com.hpms.enums.SafetyDecision;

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

    /** Safety check identifier prefixes and length limits (UC-PRES-04.3, UC-PRES-04.4, UC-PRES-04.5, SRS KQAT-xxxx). */
    public static final String SAFETY_CHECK_CODE_PREFIX = "KQAT";
    public static final String INTERACTION_CODE_PREFIX = "TT";

    /** Where an interaction came from: the internal table, or RxCheck (asked now or within the cache time). */
    public static final String INTERACTION_SOURCE_INTERNAL = "internal / cache";
    public static final String INTERACTION_SOURCE_RXCHECK = "rxcheck / external";
    public static final int JUSTIFICATION_MIN_LENGTH = 5;
    public static final int JUSTIFICATION_MAX_LENGTH = 1000;

    /**
     * Partial unique indexes of {@code prescription} (migration V20261128090000): one draft per encounter, and one
     * replacement that is not cancelled per prescription. A violation of either is a concurrent duplicate request.
     */
    public static final String UNIQUE_DRAFT_PER_ENCOUNTER = "uq_prescription_one_draft_per_encounter";
    public static final String UNIQUE_PENDING_REPLACEMENT = "uq_prescription_one_pending_replacement";

    /** Kinds of warning card a safety check shows, as stored in {@code medication_safety_check.warning_list_json}. */
    public static final String WARNING_TYPE_ALLERGY = "ALLERGY";
    public static final String WARNING_TYPE_INTERACTION = "INTERACTION";
    /** A pair of ingredients whose interaction could not be looked up: informational, it does not block. */
    public static final String WARNING_TYPE_INTERACTION_UNVERIFIED = "INTERACTION_UNVERIFIED";
    /** Severity shown on an informational card, one that asks for attention but does not need a justification. */
    public static final String WARNING_SEVERITY_INFO = "INFO";

    /** System decisions for medication safety evaluation. */
    public static final String DECISION_ALLOW = SafetyDecision.ALLOW.name();
    public static final String DECISION_WARNING = SafetyDecision.WARNING.name();
    public static final String DECISION_BLOCK = SafetyDecision.BLOCK.name();

    /** Result and severity values for allergy and DDI checks. */
    public static final String RESULT_PASSED = SafetyCheckResult.PASSED.name();
    public static final String RESULT_CONFLICT = SafetyCheckResult.CONFLICT.name();
    public static final String RESULT_UNVERIFIED = SafetyCheckResult.UNVERIFIED.name();
    public static final String SEVERITY_MILD = DdiSeverity.MILD.name();
    public static final String SEVERITY_MODERATE = DdiSeverity.MODERATE.name();
    public static final String SEVERITY_SEVERE = DdiSeverity.SEVERE.name();
}
