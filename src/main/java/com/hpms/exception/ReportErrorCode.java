package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Errors of the reports and statistics module (UC-REPORT-*).
 */
public enum ReportErrorCode implements BaseErrorCode {

    START_AFTER_END("RPT_001", "Start date cannot exceed end date.", HttpStatus.BAD_REQUEST),
    END_IN_FUTURE("RPT_002", "End date cannot be later than today.", HttpStatus.BAD_REQUEST),
    DEPARTMENT_INVALID("RPT_003",
            "Khoa không tồn tại hoặc không phải khoa điều trị nội trú. Vui lòng chọn lại khoa hoặc chọn ALL.",
            HttpStatus.BAD_REQUEST);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    ReportErrorCode(String code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }

    @Override
    public HttpStatus httpStatus() {
        return httpStatus;
    }
}
