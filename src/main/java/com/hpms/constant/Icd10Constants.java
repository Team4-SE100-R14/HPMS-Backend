package com.hpms.constant;

import java.time.Duration;

/**
 * The ICD-10 lookup a doctor uses to choose a diagnosis (REQ-EXAM-04).
 */
public final class Icd10Constants {

    private Icd10Constants() {
    }

    /** Letters or digits a search needs before it is run; spaces and signs do not count. */
    public static final int MIN_QUERY_LENGTH = 2;

    /** How many suggestions come back when the caller does not say, and the most it may ask for. */
    public static final int DEFAULT_LIMIT = 10;
    public static final int MAX_LIMIT = 20;

    /** The catalog is read from the database at most this often; a code taken out of use drops out of the list then. */
    public static final Duration CATALOG_REFRESH = Duration.ofMinutes(10);

    public static final String FOUND_MESSAGE = "Kết quả tra cứu ICD-10";
    public static final String NOT_FOUND_MESSAGE =
            "Không tìm thấy mã bệnh ICD-10 chuẩn. Vui lòng thử lại từ khóa khác";
    public static final String QUERY_TOO_SHORT_MESSAGE =
            "Từ khóa tra cứu ICD-10 phải có ít nhất " + MIN_QUERY_LENGTH + " ký tự chữ hoặc số";
}
