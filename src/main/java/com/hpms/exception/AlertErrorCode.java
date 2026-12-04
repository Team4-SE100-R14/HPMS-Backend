package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Errors of the live alert desk (UC-REC-05.3.*). An alert of another ward is reported as not found, so a caller learns
 * nothing about alerts outside their wards.
 */
public enum AlertErrorCode implements BaseErrorCode {

    ALERT_NOT_FOUND("ALT_001", "Không tìm thấy cảnh báo y tế khẩn cấp", HttpStatus.NOT_FOUND);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    AlertErrorCode(String code, String message, HttpStatus httpStatus) {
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
