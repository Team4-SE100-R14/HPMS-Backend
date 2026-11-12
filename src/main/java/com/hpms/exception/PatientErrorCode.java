package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Patient record and PII access error codes.
 */
public enum PatientErrorCode implements BaseErrorCode {

    PATIENT_NOT_FOUND("PAT_001", "Không tìm thấy hồ sơ bệnh nhân", HttpStatus.NOT_FOUND),
    PII_UNMASK_FORBIDDEN("PAT_006",
            "Bạn không có quyền xem thông tin định danh đầy đủ của bệnh nhân này.", HttpStatus.FORBIDDEN),
    PII_VALUE_NOT_SET("PAT_007", "Bệnh nhân chưa có giá trị cho thông tin này", HttpStatus.NOT_FOUND),
    PII_DECRYPTION_FAILED("PAT_008",
            "Không thể hiển thị thông tin lúc này. Vui lòng thử lại sau hoặc liên hệ Quản trị viên.",
            HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    PatientErrorCode(String code, String message, HttpStatus httpStatus) {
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
